package com.modudoc.core.pptx

import com.modudoc.core.util.Html
import com.modudoc.core.util.HtmlResult
import com.modudoc.core.util.ImageSink
import com.modudoc.core.util.Progress
import com.modudoc.core.util.Units
import com.modudoc.core.util.ZipPackage
import com.modudoc.core.util.attr
import com.modudoc.core.util.kid
import com.modudoc.core.util.kids
import com.modudoc.core.util.local
import com.modudoc.core.util.path
import org.w3c.dom.Element
import java.io.File
import java.util.Locale

/**
 * PPTX -> HTML. 슬라이드마다 원본 크기의 고정 박스를 만들고 도형을 절대 위치로 배치한다.
 * 인쇄(PDF) 시 슬라이드 1장 = PDF 1페이지.
 * 지원: 텍스트 상자/자리표시자(레이아웃·마스터 위치 상속), 글자 크기·굵게·기울임·색, 단색 채우기, 그림, 표, 그룹.
 * 미지원(근사): 그라데이션/효과, 애니메이션, 차트, SmartArt, 회전된 도형의 정확한 표현.
 */
class PptxToHtml(private val images: ImageSink) {
    private lateinit var pkg: ZipPackage
    private val themeColors = HashMap<String, String>()
    private var unsupported = 0

    companion object {
        const val R_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    }

    private data class Xfrm(val x: Double, val y: Double, val w: Double, val h: Double, val rot: Double = 0.0)
    private data class Placeholder(val type: String, val idx: String?)

    fun convert(file: File, title: String, progress: Progress = Progress.NONE): HtmlResult {
        ZipPackage(file).use { p ->
            pkg = p
            val presPart = "ppt/presentation.xml"
            val pres = p.xml(presPart)?.documentElement ?: error("ppt/presentation.xml 이 없습니다")
            val sz = pres.kid("sldSz")
            val sw = Units.emuToPx(sz?.attr("cx")?.toLongOrNull() ?: 9144000)
            val sh = Units.emuToPx(sz?.attr("cy")?.toLongOrNull() ?: 6858000)
            val rels = p.relationships(presPart)
            val slideParts = pres.kid("sldIdLst")?.kids("sldId")?.mapNotNull { rels[it.getAttributeNS(R_NS, "id")] } ?: emptyList()
            loadTheme(rels.values.firstOrNull { it.contains("theme") })

            val sb = StringBuilder()
            slideParts.forEachIndexed { i, part ->
                renderSlide(part, i + 1, sw, sh, sb)
                progress.update((i + 1f) / slideParts.size)
            }
            if (slideParts.isEmpty()) sb.append("<p style=\"padding:20px\">슬라이드가 없습니다.</p>")
            val css = """
                @page { size: ${fmt(sw / 96)}in ${fmt(sh / 96)}in; margin: 0; }
                html,body { margin:0; padding:0; background:#3c3f44; font-family:'Noto Sans CJK KR','Noto Sans KR',sans-serif; }
                .wrap { margin: 10px auto; overflow: hidden; box-shadow: 0 2px 6px rgba(0,0,0,.5); }
                .slide { position: relative; width:${fmt(sw)}px; height:${fmt(sh)}px; overflow:hidden; background:#fff; transform-origin: 0 0; }
                .sp { position:absolute; box-sizing:border-box; overflow:visible; word-break:keep-all; overflow-wrap:anywhere; }
                .sp p { margin:0; line-height:1.2; white-space:pre-wrap; }
                .sp table { border-collapse:collapse; width:100%; height:100%; }
                .sp td { border:1px solid #888; padding:2px 4px; vertical-align:top; }
                .sno { color:#ccc; font-size:12px; text-align:center; margin-top:-6px; }
                @media print {
                  html,body { background:#fff; }
                  .wrap { margin:0; box-shadow:none; width:auto !important; height:auto !important; page-break-after: always; break-after: page; }
                  .slide { transform:none !important; }
                  .sno { display:none; }
                }
            """.trimIndent()
            val script = """
                (function(){ function fit(){ var W = document.documentElement.clientWidth - 20; var s = Math.min(1, W / ${fmt(sw)});
                  if (window.matchMedia && window.matchMedia('print').matches) s = 1;
                  document.querySelectorAll('.wrap').forEach(function(w){ var sl = w.firstElementChild; sl.style.transform = 'scale(' + s + ')';
                    w.style.width = (${fmt(sw)} * s) + 'px'; w.style.height = (${fmt(sh)} * s) + 'px'; }); }
                  window.addEventListener('resize', fit); fit();
                  if (window.matchMedia) window.matchMedia('print').addListener(fit); })();
            """.trimIndent()
            val warnings = if (unsupported > 0) listOf("차트·SmartArt·특수 효과 등 일부 요소($unsupported 개)는 표시되지 않거나 단순화되었습니다.") else emptyList()
            return HtmlResult(Html.document(title, sb.toString(), css, script), title, warnings, sw / 96 * 25.4 to sh / 96 * 25.4)
        }
    }

    private fun fmt(d: Double) = String.format(Locale.US, "%.2f", d)

    private fun loadTheme(part: String?) {
        val root = part?.let { pkg.xml(it) }?.documentElement ?: return
        val scheme = root.getElementsByTagNameNS("*", "clrScheme").item(0) as? Element ?: return
        for (c in scheme.kids()) {
            val v = c.kid("srgbClr")?.attr("val") ?: c.kid("sysClr")?.attr("lastClr") ?: continue
            themeColors[c.local] = "#$v"
        }
    }

    private fun color(fillParent: Element?): String? {
        val solid = fillParent?.kid("solidFill") ?: return null
        solid.kid("srgbClr")?.attr("val")?.let { return "#$it" }
        solid.kid("sysClr")?.attr("lastClr")?.let { return "#$it" }
        solid.kid("schemeClr")?.attr("val")?.let { v ->
            val key = when (v) { "tx1" -> "dk1"; "bg1" -> "lt1"; "tx2" -> "dk2"; "bg2" -> "lt2"; else -> v }
            return themeColors[key]
        }
        return null
    }

    private fun xfrmOf(el: Element?): Xfrm? {
        val x = el ?: return null
        val off = x.kid("off") ?: return null
        val ext = x.kid("ext") ?: return null
        return Xfrm(
            Units.emuToPx(off.attr("x")?.toLongOrNull() ?: 0), Units.emuToPx(off.attr("y")?.toLongOrNull() ?: 0),
            Units.emuToPx(ext.attr("cx")?.toLongOrNull() ?: 0), Units.emuToPx(ext.attr("cy")?.toLongOrNull() ?: 0),
            (x.attr("rot")?.toDoubleOrNull() ?: 0.0) / 60000.0,
        )
    }

    private fun placeholderOf(sp: Element): Placeholder? {
        val ph = sp.getElementsByTagNameNS("*", "ph").item(0) as? Element ?: return null
        return Placeholder(ph.attr("type") ?: "body", ph.attr("idx"))
    }

    /** 레이아웃/마스터의 자리표시자 위치 맵 */
    private fun placeholderPositions(part: String?): List<Pair<Placeholder, Xfrm>> {
        val root = part?.let { pkg.xml(it) }?.documentElement ?: return emptyList()
        val tree = root.path("cSld", "spTree") ?: return emptyList()
        return tree.kids("sp").mapNotNull { sp ->
            val ph = placeholderOf(sp) ?: return@mapNotNull null
            val x = xfrmOf(sp.kid("spPr")?.kid("xfrm")) ?: return@mapNotNull null
            ph to x
        }
    }

    private fun renderSlide(part: String, number: Int, sw: Double, sh: Double, sb: StringBuilder) {
        val root = pkg.xml(part)?.documentElement ?: return
        val rels = pkg.relationships(part)
        val types = pkg.relationshipTypes(part)
        val layoutPart = types.entries.firstOrNull { it.value.endsWith("/slideLayout") }?.let { rels[it.key] }
        val masterPart = layoutPart?.let { lp ->
            val lt = pkg.relationshipTypes(lp)
            val lr = pkg.relationships(lp)
            lt.entries.firstOrNull { it.value.endsWith("/slideMaster") }?.let { lr[it.key] }
        }
        val inherited = placeholderPositions(layoutPart) + placeholderPositions(masterPart)
        val bg = color(root.path("cSld", "bg", "bgPr"))
            ?: layoutPart?.let { pkg.xml(it)?.documentElement?.path("cSld", "bg", "bgPr") }?.let { color(it) }
            ?: masterPart?.let { pkg.xml(it)?.documentElement?.path("cSld", "bg", "bgPr") }?.let { color(it) }
        sb.append("<div class=\"wrap\"><div class=\"slide\"").append(if (bg != null) " style=\"background:$bg\"" else "").append('>')
        val tree = root.path("cSld", "spTree")
        if (tree != null) renderTree(tree, rels, inherited, sb, null)
        sb.append("</div></div><div class=\"sno\">").append(number).append("</div>")
    }

    /** 그룹 좌표 변환: 자식 좌표계(chOff/chExt) -> 부모 좌표계 */
    private class GroupMap(val ox: Double, val oy: Double, val sx: Double, val sy: Double, val cx: Double, val cy: Double) {
        fun map(x: Xfrm) = Xfrm(ox + (x.x - cx) * sx, oy + (x.y - cy) * sy, x.w * sx, x.h * sy, x.rot)
    }

    private fun renderTree(tree: Element, rels: Map<String, String>, inherited: List<Pair<Placeholder, Xfrm>>, sb: StringBuilder, gm: GroupMap?) {
        for (el in tree.kids()) {
            when (el.local) {
                "sp" -> renderShape(el, rels, inherited, sb, gm)
                "pic" -> renderPicture(el, rels, sb, gm)
                "graphicFrame" -> renderGraphicFrame(el, sb, gm)
                "grpSp" -> {
                    val gx = el.kid("grpSpPr")?.kid("xfrm")
                    val outer = xfrmOf(gx)
                    val chOff = gx?.kid("chOff"); val chExt = gx?.kid("chExt")
                    val inner = if (outer != null && chOff != null && chExt != null) {
                        val cw = Units.emuToPx(chExt.attr("cx")?.toLongOrNull() ?: 1).coerceAtLeast(0.01)
                        val ch = Units.emuToPx(chExt.attr("cy")?.toLongOrNull() ?: 1).coerceAtLeast(0.01)
                        val o = gm?.map(outer) ?: outer
                        GroupMap(o.x, o.y, o.w / cw, o.h / ch, Units.emuToPx(chOff.attr("x")?.toLongOrNull() ?: 0), Units.emuToPx(chOff.attr("y")?.toLongOrNull() ?: 0))
                    } else gm
                    renderTree(el, rels, inherited, sb, inner)
                }
                "AlternateContent" -> el.kid("Fallback")?.let { renderTree(it, rels, inherited, sb, gm) } ?: run { unsupported++ }
                "cxnSp" -> {}
            }
        }
    }

    private fun boxStyle(x: Xfrm): String {
        val rot = if (x.rot != 0.0) "transform:rotate(${fmt(x.rot)}deg);" else ""
        return "left:${fmt(x.x)}px;top:${fmt(x.y)}px;width:${fmt(x.w)}px;height:${fmt(x.h)}px;$rot"
    }

    private fun renderShape(sp: Element, rels: Map<String, String>, inherited: List<Pair<Placeholder, Xfrm>>, sb: StringBuilder, gm: GroupMap?) {
        val spPr = sp.kid("spPr")
        val ph = placeholderOf(sp)
        var x = xfrmOf(spPr?.kid("xfrm"))
        if (x == null && ph != null) {
            x = inherited.firstOrNull { it.first.idx != null && it.first.idx == ph.idx }?.second
                ?: inherited.firstOrNull { it.first.type == ph.type }?.second
                ?: inherited.firstOrNull { (ph.type == "ctrTitle" && it.first.type == "title") || (ph.type == "subTitle" && it.first.type == "body") }?.second
        }
        if (x == null) return
        if (gm != null) x = gm.map(x)
        val css = StringBuilder(boxStyle(x))
        color(spPr)?.let { css.append("background:$it;") }
        spPr?.kid("ln")?.let { ln -> color(ln)?.let { css.append("border:${fmt(maxOf(1.0, Units.emuToPx(ln.attr("w")?.toLongOrNull() ?: 12700)))}px solid $it;") } }
        val geom = spPr?.kid("prstGeom")?.attr("prst")
        if (geom == "ellipse") css.append("border-radius:50%;")
        if (geom == "roundRect") css.append("border-radius:12px;")
        val body = sp.kid("txBody")
        val bodyPr = body?.kid("bodyPr")
        val anchor = bodyPr?.attr("anchor")
        val (lIns, tIns, rIns, bIns) = listOf("lIns" to 91440L, "tIns" to 45720L, "rIns" to 91440L, "bIns" to 45720L).map { (k, d) ->
            Units.emuToPx(bodyPr?.attr(k)?.toLongOrNull() ?: d)
        }
        css.append("padding:${fmt(tIns)}px ${fmt(rIns)}px ${fmt(bIns)}px ${fmt(lIns)}px;display:flex;flex-direction:column;")
        css.append(when (anchor) { "ctr" -> "justify-content:center;"; "b" -> "justify-content:flex-end;"; else -> "justify-content:flex-start;" })
        // 그림 채우기 도형
        spPr?.kid("blipFill")?.kid("blip")?.attr("embed")?.let { rid -> imageUrl(rels[rid])?.let { css.append("background-image:url('$it');background-size:cover;") } }
        sb.append("<div class=\"sp\" style=\"").append(css).append("\">")
        if (body != null) {
            val isTitle = ph?.type == "title" || ph?.type == "ctrTitle"
            renderTextBody(body, if (isTitle) 40.0 else 18.0, isTitle, sb)
        }
        sb.append("</div>")
    }

    private fun renderTextBody(body: Element, defaultSize: Double, defaultBold: Boolean, sb: StringBuilder) {
        val scale = body.kid("bodyPr")?.kid("normAutofit")?.attr("fontScale")?.toDoubleOrNull()?.div(100000.0) ?: 1.0
        for (p in body.kids("p")) {
            val pPr = p.kid("pPr")
            val algn = when (pPr?.attr("algn")) { "ctr" -> "center"; "r" -> "right"; "just" -> "justify"; else -> null }
            val lvl = pPr?.attr("lvl")?.toIntOrNull() ?: 0
            val bullet = pPr?.kid("buChar")?.attr("char")
            sb.append("<p style=\"")
            if (algn != null) sb.append("text-align:$algn;")
            if (lvl > 0) sb.append("margin-left:${lvl * 24}px;")
            sb.append("\">")
            if (bullet != null) sb.append(Html.esc(bullet)).append(' ')
            var any = false
            val endSize = p.kid("endParaRPr")?.attr("sz")?.toDoubleOrNull()?.div(100)
            for (r in p.kids()) {
                when (r.local) {
                    "r", "fld" -> {
                        val rPr = r.kid("rPr")
                        val size = (rPr?.attr("sz")?.toDoubleOrNull()?.div(100) ?: defaultSize) * scale
                        val bold = rPr?.attr("b")?.let { it == "1" || it == "true" } ?: defaultBold
                        val italic = rPr?.attr("i")?.let { it == "1" || it == "true" } ?: false
                        val u = rPr?.attr("u")?.let { it != "none" } ?: false
                        val col = color(rPr)
                        sb.append("<span style=\"font-size:${fmt(size)}pt;")
                        if (bold) sb.append("font-weight:bold;")
                        if (italic) sb.append("font-style:italic;")
                        if (u) sb.append("text-decoration:underline;")
                        if (col != null) sb.append("color:$col;")
                        sb.append("\">").append(Html.esc(r.kid("t")?.textContent ?: "")).append("</span>")
                        any = true
                    }
                    "br" -> sb.append("<br>")
                }
            }
            if (!any) sb.append("<span style=\"font-size:${fmt((endSize ?: defaultSize) * scale)}pt\">&#8203;</span>")
            sb.append("</p>")
        }
    }

    private fun imageUrl(path: String?): String? {
        val pth = path ?: return null
        val ext = pth.substringAfterLast('.').lowercase(Locale.ROOT)
        if (ext in setOf("emf", "wmf", "svg")) { unsupported++; return null }
        val bytes = pkg.bytes(pth) ?: return null
        return images.save(pth.substringAfterLast('/'), bytes)
    }

    private fun renderPicture(pic: Element, rels: Map<String, String>, sb: StringBuilder, gm: GroupMap?) {
        var x = xfrmOf(pic.kid("spPr")?.kid("xfrm")) ?: return
        if (gm != null) x = gm.map(x)
        val rid = pic.kid("blipFill")?.kid("blip")?.attr("embed") ?: return
        val url = imageUrl(rels[rid]) ?: return
        sb.append("<img class=\"sp\" style=\"").append(boxStyle(x)).append("object-fit:fill;\" src=\"").append(Html.esc(url)).append("\">")
    }

    private fun renderGraphicFrame(gf: Element, sb: StringBuilder, gm: GroupMap?) {
        var x = xfrmOf(gf.kid("xfrm")) ?: return
        if (gm != null) x = gm.map(x)
        val tbl = gf.getElementsByTagNameNS("*", "tbl").item(0) as? Element
        if (tbl == null) {
            unsupported++
            sb.append("<div class=\"sp\" style=\"").append(boxStyle(x))
                .append("border:1px dashed #aaa;color:#888;display:flex;align-items:center;justify-content:center;font-size:14px\">[차트/개체]</div>")
            return
        }
        sb.append("<div class=\"sp\" style=\"").append(boxStyle(x)).append("\"><table>")
        for (tr in tbl.kids("tr")) {
            sb.append("<tr>")
            for (tc in tr.kids("tc")) {
                if (tc.attr("hMerge") == "1" || tc.attr("vMerge") == "1") continue
                sb.append("<td")
                tc.attr("gridSpan")?.let { sb.append(" colspan=\"$it\"") }
                tc.attr("rowSpan")?.let { sb.append(" rowspan=\"$it\"") }
                color(tc.kid("tcPr"))?.let { sb.append(" style=\"background:$it\"") }
                sb.append('>')
                tc.kid("txBody")?.let { renderTextBody(it, 14.0, false, sb) }
                sb.append("</td>")
            }
            sb.append("</tr>")
        }
        sb.append("</table></div>")
    }
}

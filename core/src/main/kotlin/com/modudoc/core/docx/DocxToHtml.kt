package com.modudoc.core.docx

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
 * DOCX(WordprocessingML) -> HTML 변환기.
 * 지원: 문단/제목 스타일, 굵게·기울임·밑줄·취소선·크기·색·형광펜, 정렬, 목록(글머리표 근사),
 *       표(가로/세로 병합), 인라인 이미지, 하이퍼링크 텍스트, 페이지 나누기, 용지 크기/여백.
 * 미지원(근사 표시): 머리글/바닥글, 각주, 텍스트 상자의 정확한 위치, 도형, 수식.
 */
class DocxToHtml(private val images: ImageSink) {

    private data class RunStyle(
        val bold: Boolean? = null, val italic: Boolean? = null, val underline: Boolean? = null,
        val strike: Boolean? = null, val sizePt: Double? = null, val color: String? = null, val highlight: String? = null,
    ) {
        fun merge(o: RunStyle?) = if (o == null) this else RunStyle(
            o.bold ?: bold, o.italic ?: italic, o.underline ?: underline, o.strike ?: strike,
            o.sizePt ?: sizePt, o.color ?: color, o.highlight ?: highlight,
        )
    }

    private data class StyleDef(val run: RunStyle?, val basedOn: String?, val align: String?, val headingLevel: Int?)

    private lateinit var pkg: ZipPackage
    private lateinit var rels: Map<String, String>
    private val styles = HashMap<String, StyleDef>()
    private var defaultRun = RunStyle(sizePt = 10.0)
    private var defaultParaStyle: String? = null
    private var unsupported = 0

    fun convert(file: File, title: String, progress: Progress = Progress.NONE): HtmlResult {
        ZipPackage(file).use { p ->
            pkg = p
            val mainPart = "word/document.xml"
            rels = p.relationships(mainPart)
            loadStyles()
            val doc = p.xml(mainPart) ?: error("word/document.xml 이 없습니다")
            val body = doc.documentElement.kid("body") ?: error("문서 본문이 없습니다")
            val sb = StringBuilder()
            val blocks = body.kids()
            blocks.forEachIndexed { i, el ->
                renderBlock(el, sb)
                if (i % 50 == 0) progress.update(i.toFloat() / blocks.size)
            }
            val sect = body.kid("sectPr")
            val pageCss = sect?.let { pageCss(it) } ?: "@page { size: A4; margin: 20mm; }"
            val pgSz = sect?.kid("pgSz")
            val pageMm = pgSz?.let { (it.attr("w")?.toDoubleOrNull() ?: 11906.0) / 56.7 to (it.attr("h")?.toDoubleOrNull() ?: 16838.0) / 56.7 }
            val warnings = buildList {
                if (unsupported > 0) add("도형·텍스트 상자·수식 등 일부 개체($unsupported 개)는 위치나 모양이 원본과 다를 수 있습니다.")
            }
            val html = Html.document(title, "<div class=\"page\">$sb</div>", Html.baseCss(pageCss))
            progress.update(1f)
            return HtmlResult(html, title, warnings, pageMm)
        }
    }

    // ---------- 스타일 ----------
    private fun loadStyles() {
        val doc = pkg.xml("word/styles.xml") ?: return
        val root = doc.documentElement
        root.path("docDefaults", "rPrDefault", "rPr")?.let { defaultRun = defaultRun.merge(parseRunPr(it)) }
        for (s in root.kids("style")) {
            val id = s.attr("styleId") ?: continue
            val name = s.kid("name")?.attr("val")?.lowercase(Locale.ROOT) ?: ""
            val heading = Regex("heading (\\d)").find(name)?.groupValues?.get(1)?.toIntOrNull()
                ?: if (name == "title") 1 else null
            styles[id] = StyleDef(
                run = s.kid("rPr")?.let { parseRunPr(it) },
                basedOn = s.kid("basedOn")?.attr("val"),
                align = s.path("pPr", "jc")?.attr("val"),
                headingLevel = heading,
            )
            if (s.attr("type") == "paragraph" && (s.attr("default") == "1" || s.attr("default") == "true")) defaultParaStyle = id
        }
    }

    private fun styleChainRun(id: String?, depth: Int = 0): RunStyle? {
        if (id == null || depth > 10) return null
        val st = styles[id] ?: return null
        val base = styleChainRun(st.basedOn, depth + 1) ?: RunStyle()
        return base.merge(st.run)
    }

    private fun styleChainAlign(id: String?, depth: Int = 0): String? {
        if (id == null || depth > 10) return null
        val st = styles[id] ?: return null
        return st.align ?: styleChainAlign(st.basedOn, depth + 1)
    }

    private fun onOff(el: Element?): Boolean? {
        if (el == null) return null
        val v = el.attr("val") ?: return true
        return v !in setOf("0", "false", "off", "none")
    }

    private fun parseRunPr(rPr: Element): RunStyle = RunStyle(
        bold = onOff(rPr.kid("b")),
        italic = onOff(rPr.kid("i")),
        underline = rPr.kid("u")?.let { (it.attr("val") ?: "single") != "none" },
        strike = onOff(rPr.kid("strike")) ?: onOff(rPr.kid("dstrike")),
        sizePt = rPr.kid("sz")?.attr("val")?.toDoubleOrNull()?.div(2),
        color = rPr.kid("color")?.attr("val")?.takeIf { it != "auto" && it.length == 6 }?.let { "#$it" },
        highlight = rPr.kid("highlight")?.attr("val")?.let { highlightColor(it) }
            ?: rPr.kid("shd")?.attr("fill")?.takeIf { it.length == 6 && it != "auto" && it.uppercase() != "FFFFFF" }?.let { "#$it" },
    )

    private fun highlightColor(v: String) = when (v) {
        "yellow" -> "#ffff00"; "green" -> "#00ff00"; "cyan" -> "#00ffff"; "magenta" -> "#ff00ff"
        "blue" -> "#0000ff"; "red" -> "#ff0000"; "darkBlue" -> "#000080"; "darkCyan" -> "#008080"
        "darkGreen" -> "#008000"; "darkMagenta" -> "#800080"; "darkRed" -> "#800000"; "darkYellow" -> "#808000"
        "darkGray" -> "#808080"; "lightGray" -> "#c0c0c0"; "black" -> "#000000"
        else -> null
    }

    private fun pageCss(sectPr: Element): String {
        val pg = sectPr.kid("pgSz")
        val w = pg?.attr("w")?.toIntOrNull() ?: 11906
        val h = pg?.attr("h")?.toIntOrNull() ?: 16838
        val m = sectPr.kid("pgMar")
        fun mm(twip: String?, def: Int) = ((twip?.toIntOrNull() ?: def) / 56.7)
        return String.format(
            Locale.US, "@page { size: %.1fmm %.1fmm; margin: %.1fmm %.1fmm %.1fmm %.1fmm; }",
            w / 56.7, h / 56.7, mm(m?.attr("top"), 1440), mm(m?.attr("right"), 1440),
            mm(m?.attr("bottom"), 1440), mm(m?.attr("left"), 1440),
        )
    }

    // ---------- 블록 ----------
    private fun renderBlock(el: Element, sb: StringBuilder) {
        when (el.local) {
            "p" -> renderParagraph(el, sb)
            "tbl" -> renderTable(el, sb)
            "sdt" -> el.kid("sdtContent")?.kids()?.forEach { renderBlock(it, sb) }
            "customXml", "ins", "smartTag" -> el.kids().forEach { renderBlock(it, sb) }
        }
    }

    private fun renderParagraph(p: Element, sb: StringBuilder) {
        val pPr = p.kid("pPr")
        val styleId = pPr?.kid("pStyle")?.attr("val") ?: defaultParaStyle
        val styleDef = styleId?.let { styles[it] }
        val paraRun = defaultRun.merge(styleChainRun(styleId))
        val align = pPr?.kid("jc")?.attr("val") ?: styleChainAlign(styleId)
        val heading = styleDef?.headingLevel
        val isList = pPr?.kid("numPr") != null
        val ilvl = pPr?.path("numPr", "ilvl")?.attr("val")?.toIntOrNull() ?: 0

        val css = StringBuilder()
        when (align) {
            "center" -> css.append("text-align:center;")
            "right", "end" -> css.append("text-align:right;")
            "both", "distribute" -> css.append("text-align:justify;")
        }
        pPr?.kid("ind")?.let { ind ->
            val left = (ind.attr("left") ?: ind.attr("start"))?.toIntOrNull()
            if (left != null && left > 0) css.append("margin-left:${Units.twipToPx(left).toInt()}px;")
            ind.attr("firstLine")?.toIntOrNull()?.let { css.append("text-indent:${Units.twipToPx(it).toInt()}px;") }
            ind.attr("hanging")?.toIntOrNull()?.let { css.append("text-indent:-${Units.twipToPx(it).toInt()}px;") }
        }
        pPr?.kid("spacing")?.let { sp ->
            sp.attr("before")?.toIntOrNull()?.let { css.append("margin-top:${Units.twipToPx(it).toInt()}px;") }
            sp.attr("after")?.toIntOrNull()?.let { css.append("margin-bottom:${Units.twipToPx(it).toInt()}px;") }
        }
        if (isList && css.indexOf("margin-left") < 0) css.append("margin-left:${18 + ilvl * 18}px;")
        if (pPr?.kid("pageBreakBefore") != null) sb.append("<div class=\"pb\"></div>")

        val tag = if (heading != null) "h${heading.coerceIn(1, 6)}" else "p"
        val inner = StringBuilder()
        if (isList) inner.append(if (ilvl % 2 == 0) "• " else "◦ ")
        renderInlines(p, paraRun, inner, sb)
        sb.append('<').append(tag)
        if (css.isNotEmpty()) sb.append(" style=\"").append(css).append('"')
        sb.append('>').append(inner).append("</").append(tag).append('>')
    }

    private fun renderInlines(container: Element, paraRun: RunStyle, inner: StringBuilder, outer: StringBuilder) {
        for (c in container.kids()) {
            when (c.local) {
                "r" -> renderRun(c, paraRun, inner)
                "hyperlink", "ins", "smartTag", "fldSimple", "customXml", "bdo", "dir" -> renderInlines(c, paraRun, inner, outer)
                "sdt" -> c.kid("sdtContent")?.let { renderInlines(it, paraRun, inner, outer) }
                "oMath", "oMathPara" -> { unsupported++; inner.append("<i>[수식] ").append(Html.esc(c.textContent ?: "")).append("</i>") }
            }
        }
    }

    private fun renderRun(r: Element, paraRun: RunStyle, inner: StringBuilder) {
        val rPr = r.kid("rPr")
        val rs = paraRun.merge(styleChainRun(rPr?.kid("rStyle")?.attr("val"))).merge(rPr?.let { parseRunPr(it) })
        val text = StringBuilder()
        for (c in r.kids()) {
            when (c.local) {
                "t" -> text.append(Html.esc(c.textContent ?: ""))
                "tab" -> text.append("&emsp;")
                "br" -> if (c.attr("type") == "page") text.append("<span class=\"pb\" style=\"display:block\"></span>") else text.append("<br>")
                "cr" -> text.append("<br>")
                "noBreakHyphen" -> text.append("-")
                "sym" -> c.attr("char")?.toIntOrNull(16)?.let { text.append(Html.esc(String(Character.toChars(if (it >= 0xF000) it - 0xF000 else it)))) }
                "drawing" -> text.append(renderDrawing(c))
                "pict", "object" -> text.append(renderVml(c))
                "AlternateContent" -> c.kid("Fallback")?.let { fb -> fb.kids().forEach { k -> if (k.local == "pict") text.append(renderVml(k)) } }
                    ?: run { unsupported++ }
            }
        }
        if (text.isEmpty()) return
        val css = StringBuilder()
        if (rs.bold == true) css.append("font-weight:bold;")
        if (rs.italic == true) css.append("font-style:italic;")
        val deco = listOfNotNull(if (rs.underline == true) "underline" else null, if (rs.strike == true) "line-through" else null)
        if (deco.isNotEmpty()) css.append("text-decoration:${deco.joinToString(" ")};")
        rs.sizePt?.let { css.append(String.format(Locale.US, "font-size:%.1fpt;", it)) }
        rs.color?.let { css.append("color:$it;") }
        rs.highlight?.let { css.append("background:$it;") }
        if (css.isEmpty()) inner.append(text) else inner.append("<span style=\"").append(css).append("\">").append(text).append("</span>")
    }

    private fun renderDrawing(d: Element): String {
        val blip = d.getElementsByTagNameNS("*", "blip").item(0) as? Element
        val extent = d.getElementsByTagNameNS("*", "extent").item(0) as? Element
        val rid = blip?.attr("embed")
        if (rid == null) {
            // 텍스트 상자 등: 텍스트만 추출해 표시
            val txbx = d.getElementsByTagNameNS("*", "txbxContent").item(0) as? Element
            unsupported++
            if (txbx != null) {
                val sb = StringBuilder("<div style=\"border:1px dashed #999;padding:4px;margin:4px 0\">")
                txbx.kids().forEach { renderBlock(it, sb) }
                return sb.append("</div>").toString()
            }
            return ""
        }
        val w = extent?.attr("cx")?.toLongOrNull()?.let { Units.emuToPx(it).toInt() }
        return imageTag(rid, w)
    }

    private fun renderVml(el: Element): String {
        val img = el.getElementsByTagNameNS("*", "imagedata").item(0) as? Element ?: run { unsupported++; return "" }
        val rid = img.attr("id") ?: return ""
        return imageTag(rid, null)
    }

    private fun imageTag(rid: String, widthPx: Int?): String {
        val path = rels[rid] ?: return ""
        val bytes = pkg.bytes(path) ?: return ""
        val ext = path.substringAfterLast('.', "png").lowercase(Locale.ROOT)
        if (ext in setOf("emf", "wmf")) { unsupported++; return "<span style=\"color:#888\">[그림: ${ext.uppercase(Locale.ROOT)} 형식은 표시할 수 없습니다]</span>" }
        val url = images.save(path.substringAfterLast('/'), bytes) ?: return ""
        val style = if (widthPx != null && widthPx > 0) " style=\"width:${widthPx}px\"" else ""
        return "<img src=\"${Html.esc(url)}\"$style>"
    }

    // ---------- 표 ----------
    private class CellInfo(val tc: Element, val col: Int, val span: Int, var rowSpan: Int = 1, val continueMerge: Boolean)

    private fun renderTable(tbl: Element, sb: StringBuilder) {
        val rows = tbl.kids("tr")
        val grid = ArrayList<List<CellInfo>>()
        for (tr in rows) {
            var col = 0
            val cells = ArrayList<CellInfo>()
            for (tc in tr.kids().flatMap { if (it.local == "sdt") it.kid("sdtContent")?.kids("tc") ?: emptyList() else listOf(it) }) {
                if (tc.local != "tc") continue
                val tcPr = tc.kid("tcPr")
                val span = tcPr?.kid("gridSpan")?.attr("val")?.toIntOrNull() ?: 1
                val vm = tcPr?.kid("vMerge")
                val cont = vm != null && (vm.attr("val") ?: "continue") == "continue"
                cells.add(CellInfo(tc, col, span, continueMerge = cont))
                col += span
            }
            grid.add(cells)
        }
        // 세로 병합 계산
        for (ri in grid.indices) for (cell in grid[ri]) {
            if (cell.continueMerge) continue
            var rr = ri + 1
            while (rr < grid.size) {
                val below = grid[rr].firstOrNull { it.col == cell.col } ?: break
                if (!below.continueMerge) break
                cell.rowSpan++; rr++
            }
        }
        val tblW = tbl.path("tblPr", "tblW")
        val widthCss = if (tblW?.attr("type") == "pct") "width:100%;" else ""
        sb.append("<table style=\"$widthCss\">")
        for (cells in grid) {
            sb.append("<tr>")
            for (c in cells) {
                if (c.continueMerge) continue
                sb.append("<td")
                if (c.span > 1) sb.append(" colspan=\"").append(c.span).append('"')
                if (c.rowSpan > 1) sb.append(" rowspan=\"").append(c.rowSpan).append('"')
                val tcPr = c.tc.kid("tcPr")
                val css = StringBuilder()
                tcPr?.kid("shd")?.attr("fill")?.takeIf { it.length == 6 && it != "auto" }?.let { css.append("background:#$it;") }
                tcPr?.kid("tcW")?.takeIf { it.attr("type") == "dxa" }?.attr("w")?.toIntOrNull()?.let { css.append("width:${Units.twipToPx(it).toInt()}px;") }
                when (tcPr?.kid("vAlign")?.attr("val")) { "center" -> css.append("vertical-align:middle;"); "bottom" -> css.append("vertical-align:bottom;") }
                if (css.isNotEmpty()) sb.append(" style=\"").append(css).append('"')
                sb.append('>')
                c.tc.kids().forEach { renderBlock(it, sb) }
                sb.append("</td>")
            }
            sb.append("</tr>")
        }
        sb.append("</table>")
    }
}

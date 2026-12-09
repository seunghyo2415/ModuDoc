package com.modudoc.core.hwpx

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
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.File
import java.util.Locale

/** HWPX 패키지 공통 정보 (구역 파일 목록, 바이너리 매니페스트) */
internal object HwpxPackage {
    fun sectionParts(pkg: ZipPackage): List<String> {
        val hpf = pkg.xml("Contents/content.hpf")?.documentElement
        if (hpf != null) {
            val items = hpf.getElementsByTagNameNS("*", "item").let { l -> (0 until l.length).map { l.item(it) as Element } }
            val byId = items.associateBy({ it.attr("id") ?: "" }, { it.attr("href") ?: "" })
            val spine = hpf.getElementsByTagNameNS("*", "itemref").let { l -> (0 until l.length).map { l.item(it) as Element } }
            val parts = spine.mapNotNull { byId[it.attr("idref")] }.filter { it.contains("section", true) }
                .map { if (it.startsWith("Contents/")) it else ZipPackage.resolve("Contents/content.hpf", it) }
            if (parts.isNotEmpty()) return parts
        }
        return pkg.entryNames.filter { Regex("Contents/section\\d+\\.xml").matches(it) }
            .sortedBy { it.removePrefix("Contents/section").removeSuffix(".xml").toIntOrNull() ?: 0 }
    }

    fun binaryItems(pkg: ZipPackage): Map<String, String> {
        val hpf = pkg.xml("Contents/content.hpf")?.documentElement ?: return emptyMap()
        val items = hpf.getElementsByTagNameNS("*", "item")
        return (0 until items.length).map { items.item(it) as Element }.associate { (it.attr("id") ?: "") to (it.attr("href") ?: "") }
    }
}

/**
 * HWPX(OWPML, KS X 6101) -> HTML. ZIP 안의 Contents/header.xml, section*.xml 을 DOM 으로 읽는다.
 * 지원: 문단 정렬, 글자 모양(굵게/기울임/밑줄/크기/색), 표(병합), 그림, 글상자 텍스트.
 * 한계: 쪽 레이아웃, 머리말/꼬리말, 각주, 도형 위치, 수식, 차트.
 */
class HwpxToHtml(private val images: ImageSink) {
    private class CharStyle(val css: String)

    private val charStyles = HashMap<String, CharStyle>()
    private val paraAlign = HashMap<String, String>()
    private lateinit var pkg: ZipPackage
    private lateinit var binItems: Map<String, String>
    private var unsupported = 0

    fun convert(file: File, title: String, progress: Progress = Progress.NONE): HtmlResult {
        ZipPackage(file).use { p ->
            pkg = p
            loadHeader()
            binItems = HwpxPackage.binaryItems(p)
            val sb = StringBuilder()
            val parts = HwpxPackage.sectionParts(p)
            parts.forEachIndexed { i, part ->
                if (i > 0) sb.append("<div class=\"pb\"></div>")
                val root = p.xml(part)?.documentElement ?: return@forEachIndexed
                root.kids("p").forEach { renderParagraph(it, sb) }
                progress.update((i + 1f) / parts.size)
            }
            if (parts.isEmpty()) error("HWPX 본문(section)을 찾을 수 없습니다")
            val warnings = buildList {
                add("한글 문서는 쪽 나눔·글상자·도형 위치가 원본과 다를 수 있습니다. (텍스트와 표 위주로 표시)")
                if (unsupported > 0) add("도형·수식 등 $unsupported 개 요소는 생략되었습니다.")
            }
            return HtmlResult(Html.document(title, "<div class=\"page\">$sb</div>"), title, warnings)
        }
    }

    private fun loadHeader() {
        val root = pkg.xml("Contents/header.xml")?.documentElement ?: return
        val charPrs = root.getElementsByTagNameNS("*", "charPr")
        for (i in 0 until charPrs.length) {
            val c = charPrs.item(i) as Element
            val id = c.attr("id") ?: continue
            val css = StringBuilder()
            c.attr("height")?.toIntOrNull()?.let { css.append(String.format(Locale.US, "font-size:%.1fpt;", it / 100.0)) }
            c.attr("textColor")?.takeIf { it.startsWith("#") && it.length == 7 && it != "#000000" }?.let { css.append("color:$it;") }
            if (c.kid("bold") != null) css.append("font-weight:bold;")
            if (c.kid("italic") != null) css.append("font-style:italic;")
            val deco = buildList {
                c.kid("underline")?.attr("type")?.let { if (it != "NONE") add("underline") }
                c.kid("strikeout")?.attr("shape")?.let { if (it != "NONE" && it != "3D") add("line-through") }
            }
            if (deco.isNotEmpty()) css.append("text-decoration:${deco.joinToString(" ")};")
            if (c.kid("supscript") != null) css.append("vertical-align:super;font-size:smaller;")
            if (c.kid("subscript") != null) css.append("vertical-align:sub;font-size:smaller;")
            charStyles[id] = CharStyle(css.toString())
        }
        val paraPrs = root.getElementsByTagNameNS("*", "paraPr")
        for (i in 0 until paraPrs.length) {
            val p = paraPrs.item(i) as Element
            val id = p.attr("id") ?: continue
            val align = (p.getElementsByTagNameNS("*", "align").item(0) as? Element)?.attr("horizontal") ?: continue
            paraAlign[id] = when (align) { "CENTER" -> "center"; "RIGHT" -> "right"; "JUSTIFY", "DISTRIBUTE", "DISTRIBUTE_SPACE" -> "justify"; else -> "left" }
        }
    }

    fun renderParagraph(p: Element, out: StringBuilder) {
        val align = paraAlign[p.attr("paraPrIDRef")]
        val pOpen = if (align != null && align != "left") "<p style=\"text-align:$align\">" else "<p>"
        val para = StringBuilder()
        fun flush(force: Boolean) {
            if (para.isNotEmpty() || force) out.append(pOpen).append(para).append("</p>")
            para.setLength(0)
        }
        if (p.attr("pageBreak") == "1") out.append("<div class=\"pb\"></div>")
        var hadBlock = false
        for (run in p.kids("run")) {
            val st = charStyles[run.attr("charPrIDRef")]?.css ?: ""
            for (el in run.kids()) {
                when (el.local) {
                    "t" -> {
                        val txt = StringBuilder()
                        var n: Node? = el.firstChild
                        while (n != null) {
                            when {
                                n.nodeType == Node.TEXT_NODE || n.nodeType == Node.CDATA_SECTION_NODE -> txt.append(Html.esc(n.nodeValue ?: ""))
                                n is Element -> when (n.local) {
                                    "tab" -> txt.append("&emsp;")
                                    "lineBreak" -> txt.append("<br>")
                                    "hyphen" -> txt.append("-")
                                    "nbSpace", "fwSpace" -> txt.append("&nbsp;")
                                    else -> txt.append(Html.esc(n.textContent ?: ""))
                                }
                            }
                            n = n.nextSibling
                        }
                        if (txt.isNotEmpty()) {
                            if (st.isEmpty()) para.append(txt) else para.append("<span style=\"").append(st).append("\">").append(txt).append("</span>")
                        }
                    }
                    "tbl" -> { flush(false); renderTable(el, out); hadBlock = true }
                    "pic" -> para.append(renderPicture(el))
                    "rect", "ellipse", "polygon", "curve", "arc", "container" -> {
                        val sub = el.getElementsByTagNameNS("*", "subList").item(0) as? Element
                        if (sub != null) {
                            flush(false)
                            out.append("<div style=\"border:1px solid #bbb;padding:4px;margin:4px 0\">")
                            sub.kids("p").forEach { renderParagraph(it, out) }
                            out.append("</div>")
                            hadBlock = true
                        } else unsupported++
                    }
                    "equation" -> { unsupported++; para.append("<i style=\"color:#888\">[수식]</i>") }
                    "secPr", "ctrl", "linesegarray" -> {}
                    else -> {}
                }
            }
        }
        flush(!hadBlock)
    }

    private fun renderPicture(pic: Element): String {
        val img = pic.getElementsByTagNameNS("*", "img").item(0) as? Element ?: run { unsupported++; return "" }
        val ref = img.attr("binaryItemIDRef") ?: return ""
        val href = binItems[ref] ?: "BinData/$ref"
        val bytes = pkg.bytes(href) ?: pkg.entryNames.firstOrNull { it.startsWith("BinData/$ref") }?.let { pkg.bytes(it) } ?: run { unsupported++; return "" }
        val ext = href.substringAfterLast('.').lowercase(Locale.ROOT)
        if (ext in setOf("wmf", "emf")) { unsupported++; return "" }
        val url = images.save(href.substringAfterLast('/'), bytes) ?: return ""
        val w = (pic.kid("curSz") ?: pic.kid("sz"))?.attr("width")?.toLongOrNull()?.let { Units.hwpToPx(it).toInt() }
        return "<img src=\"${Html.esc(url)}\"" + (if (w != null && w > 0) " style=\"width:${w}px\"" else "") + ">"
    }

    private fun renderTable(tbl: Element, out: StringBuilder) {
        out.append("<table>")
        for (tr in tbl.kids("tr")) {
            out.append("<tr>")
            for (tc in tr.kids("tc")) {
                val span = tc.kid("cellSpan")
                val cs = span?.attr("colSpan")?.toIntOrNull() ?: 1
                val rs = span?.attr("rowSpan")?.toIntOrNull() ?: 1
                out.append("<td")
                if (cs > 1) out.append(" colspan=\"$cs\"")
                if (rs > 1) out.append(" rowspan=\"$rs\"")
                tc.kid("cellSz")?.attr("width")?.toLongOrNull()?.let { out.append(" style=\"width:${Units.hwpToPx(it).toInt()}px\"") }
                out.append('>')
                tc.kid("subList")?.kids("p")?.forEach { renderParagraph(it, out) }
                out.append("</td>")
            }
            out.append("</tr>")
        }
        out.append("</table>")
    }
}

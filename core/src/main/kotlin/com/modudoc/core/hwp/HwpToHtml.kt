package com.modudoc.core.hwp

import com.modudoc.core.util.Html
import com.modudoc.core.util.HtmlResult
import com.modudoc.core.util.ImageSink
import com.modudoc.core.util.Progress
import com.modudoc.core.util.Units
import kr.dogfoot.hwplib.`object`.HWPFile
import kr.dogfoot.hwplib.`object`.bodytext.control.Control
import kr.dogfoot.hwplib.`object`.bodytext.control.ControlTable
import kr.dogfoot.hwplib.`object`.bodytext.control.ControlType
import kr.dogfoot.hwplib.`object`.bodytext.control.gso.ControlPicture
import kr.dogfoot.hwplib.`object`.bodytext.control.gso.ControlRectangle
import kr.dogfoot.hwplib.`object`.bodytext.control.gso.GsoControl
import kr.dogfoot.hwplib.`object`.bodytext.paragraph.Paragraph
import kr.dogfoot.hwplib.`object`.bodytext.paragraph.text.HWPCharType
import kr.dogfoot.hwplib.`object`.docinfo.parashape.Alignment
import kr.dogfoot.hwplib.reader.HWPReader
import java.io.File
import java.util.Locale

/**
 * HWP(5.0 바이너리) -> HTML. hwplib 으로 읽은 객체 모델을 순회한다.
 * 우선순위: 텍스트와 표가 깨지지 않게 표시. 글자 모양(굵게/기울임/밑줄/크기/색), 문단 정렬, 그림 지원.
 * 한계: 쪽 레이아웃(줄/쪽 나눔 위치), 머리말·꼬리말, 각주, 글상자 위치, 도형·수식·차트는 원본과 다르거나 생략됨.
 * HWP 3.x 이하(구버전) 및 배포용(암호화) 문서는 지원하지 않음.
 */
class HwpToHtml(private val images: ImageSink) {
    private lateinit var hwp: HWPFile
    private var unsupported = 0
    private val imageCache = HashMap<Int, String?>()

    fun convert(file: File, title: String, progress: Progress = Progress.NONE): HtmlResult {
        hwp = try {
            HWPReader.fromFile(file)
        } catch (e: Exception) {
            throw IllegalArgumentException("HWP 파일을 읽을 수 없습니다. (HWP 5.0 이상만 지원, 배포용/암호 문서 불가) - ${e.message}", e)
        }
        val sb = StringBuilder()
        val sections = hwp.bodyText.sectionList
        sections.forEachIndexed { si, section ->
            if (si > 0) sb.append("<div class=\"pb\"></div>")
            val paras = section.paragraphs
            paras.forEachIndexed { pi, p ->
                renderParagraph(p, sb)
                if (pi % 100 == 0) progress.update((si + pi.toFloat() / paras.size.coerceAtLeast(1)) / sections.size)
            }
        }
        val warnings = buildList {
            add("HWP 문서는 쪽 나눔·글상자·도형 위치가 원본과 다를 수 있습니다. (텍스트와 표 위주로 표시)")
            if (unsupported > 0) add("도형·수식·머리말/꼬리말 등 $unsupported 개 요소는 생략되었습니다.")
        }
        progress.update(1f)
        return HtmlResult(Html.document(title, "<div class=\"page\">$sb</div>"), title, warnings)
    }

    private fun alignCss(p: Paragraph): String {
        val ps = hwp.docInfo.paraShapeList.getOrNull(p.header.paraShapeId) ?: return ""
        return when (ps.property1.alignment) {
            Alignment.Center -> "text-align:center;"
            Alignment.Right -> "text-align:right;"
            Alignment.Justify, Alignment.Distribute, Alignment.Divide -> "text-align:justify;"
            else -> ""
        }
    }

    private fun spanStyle(shapeId: Int): String {
        val cs = hwp.docInfo.charShapeList.getOrNull(shapeId) ?: return ""
        val sb = StringBuilder()
        val pr = cs.property
        if (pr.isBold) sb.append("font-weight:bold;")
        if (pr.isItalic) sb.append("font-style:italic;")
        val deco = buildList {
            if (pr.underLineSort.name != "None") add("underline")
            if (pr.isStrikeLine) add("line-through")
        }
        if (deco.isNotEmpty()) sb.append("text-decoration:${deco.joinToString(" ")};")
        if (cs.baseSize > 0) sb.append(String.format(Locale.US, "font-size:%.1fpt;", cs.baseSize / 100.0))
        val c = cs.charColor
        if (c.r.toInt() != 0 || c.g.toInt() != 0 || c.b.toInt() != 0) sb.append(String.format("color:#%02x%02x%02x;", c.r.toInt(), c.g.toInt(), c.b.toInt()))
        if (pr.isSuperScript) sb.append("vertical-align:super;font-size:smaller;")
        if (pr.isSubScript) sb.append("vertical-align:sub;font-size:smaller;")
        return sb.toString()
    }

    /** 문단 렌더링. 표는 블록 요소이므로 문단을 끊고 출력한다. */
    fun renderParagraph(p: Paragraph, out: StringBuilder) {
        val pCss = alignCss(p)
        val chars = p.text?.charList ?: emptyList()
        val controls = p.controlList ?: emptyList<Control>()
        val shapes = p.charShape?.positonShapeIdPairList?.sortedBy { it.position } ?: emptyList()
        var shapeIdx = 0
        var currentShape = shapes.firstOrNull()?.shapeId?.toInt() ?: 0
        var pos = 0L
        var ctrlIdx = 0

        val para = StringBuilder()
        val run = StringBuilder()
        var runShape = -1
        fun flushRun() {
            if (run.isEmpty()) return
            val st = spanStyle(runShape)
            if (st.isEmpty()) para.append(run) else para.append("<span style=\"").append(st).append("\">").append(run).append("</span>")
            run.setLength(0)
        }
        fun flushPara(force: Boolean) {
            flushRun()
            if (para.isNotEmpty() || force) {
                out.append("<p").append(if (pCss.isNotEmpty()) " style=\"$pCss\"" else "").append('>').append(para).append("</p>")
            }
            para.setLength(0)
        }

        for (ch in chars) {
            while (shapeIdx + 1 < shapes.size && shapes[shapeIdx + 1].position <= pos) {
                shapeIdx++; currentShape = shapes[shapeIdx].shapeId.toInt()
            }
            if (currentShape != runShape) { flushRun(); runShape = currentShape }
            when (ch.type) {
                HWPCharType.Normal -> {
                    val code = ch.code
                    if (code != 13) run.append(Html.esc(code.toChar().toString()))
                }
                HWPCharType.ControlChar -> when (ch.code) {
                    10 -> run.append("<br>")
                    24 -> run.append("-")
                    30, 31 -> run.append("&nbsp;")
                }
                HWPCharType.ControlInline -> if (ch.code == 9) run.append("&emsp;")
                HWPCharType.ControlExtend -> {
                    val ctrl = controls.getOrNull(ctrlIdx++)
                    if (ctrl != null) {
                        when {
                            ctrl is ControlTable -> { flushPara(false); renderTable(ctrl, out) }
                            ctrl is GsoControl -> { flushRun(); para.append(renderGso(ctrl)) }
                            ctrl.type == ControlType.SectionDefine || ctrl.type == ControlType.ColumnDefine -> {}
                            ctrl.type == ControlType.Header || ctrl.type == ControlType.Footer ||
                                ctrl.type == ControlType.Footnote || ctrl.type == ControlType.Endnote -> unsupported++
                            ctrl.type == ControlType.Equation -> { unsupported++; run.append("<i style=\"color:#888\">[수식]</i>") }
                            else -> {}
                        }
                    }
                }
                else -> {}
            }
            pos += ch.charSize
        }
        flushPara(chars.isEmpty() || para.isNotEmpty() || run.isNotEmpty() || out.isEmpty())
    }

    private fun renderGso(g: GsoControl): String = when (g) {
        is ControlPicture -> {
            val id = g.shapeComponentPicture?.pictureInfo?.binItemID ?: 0
            val url = imageUrl(id)
            val w = Units.hwpToPx(g.header.width).toInt()
            if (url != null) "<img src=\"${Html.esc(url)}\"" + (if (w > 0) " style=\"width:${w}px\"" else "") + ">"
            else { unsupported++; "" }
        }
        is ControlRectangle -> {
            val tb = g.textBox
            if (tb != null) {
                val sb = StringBuilder("<div style=\"border:1px solid #bbb;padding:4px;margin:4px 0\">")
                tb.paragraphList.forEach { renderParagraph(it, sb) }
                sb.append("</div>").toString()
            } else { unsupported++; "" }
        }
        else -> { unsupported++; "" }
    }

    private fun imageUrl(binId: Int): String? = imageCache.getOrPut(binId) {
        val list = hwp.binData.embeddedBinaryDataList
        val data = list.firstOrNull { e ->
            val nm = e.name ?: return@firstOrNull false
            nm.length >= 7 && nm.startsWith("BIN", true) && nm.substring(3, 7).toIntOrNull(16) == binId
        } ?: return@getOrPut null
        val ext = data.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext in setOf("wmf", "emf", "ole")) null else images.save(data.name, data.data)
    }

    private fun renderTable(t: ControlTable, out: StringBuilder) {
        out.append("<table>")
        for (row in t.rowList) {
            out.append("<tr>")
            for (cell in row.cellList) {
                val lh = cell.listHeader
                out.append("<td")
                if (lh.colSpan > 1) out.append(" colspan=\"").append(lh.colSpan).append('"')
                if (lh.rowSpan > 1) out.append(" rowspan=\"").append(lh.rowSpan).append('"')
                val w = Units.hwpToPx(lh.width).toInt()
                if (w > 0) out.append(" style=\"width:${w}px\"")
                out.append('>')
                cell.paragraphList.forEach { renderParagraph(it, out) }
                out.append("</td>")
            }
            out.append("</tr>")
        }
        out.append("</table>")
    }
}

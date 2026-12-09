package com.modudoc.core.edit

import com.modudoc.core.DocFormat
import com.modudoc.core.util.Xml
import com.modudoc.core.util.ZipPackage
import com.modudoc.core.util.attr
import com.modudoc.core.util.descendants
import com.modudoc.core.util.hasAncestor
import com.modudoc.core.util.kid
import com.modudoc.core.util.kids
import com.modudoc.core.util.local
import com.modudoc.core.util.removeSelf
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File
import java.io.OutputStream

/** DOCX 문단 편집: word/document.xml 을 DOM 으로 수정 */
class DocxParagraphDocument(file: File) : ParagraphDocument {
    override val format = DocFormat.DOCX
    private val pkg = ZipPackage(file)
    private val part = "word/document.xml"
    private val doc: Document = pkg.xml(part) ?: error("word/document.xml 이 없습니다")
    private var paras: List<Element> = emptyList()
    override var isModified = false
        private set

    init { refresh() }

    private fun refresh() {
        val body = doc.documentElement.kid("body") ?: error("본문 없음")
        paras = body.descendants("p").filter { it.namespaceURI == W }
    }

    private fun textOf(p: Element): String {
        val sb = StringBuilder()
        fun walk(e: Element) {
            for (c in e.kids()) when (c.local) {
                "t" -> if (!c.hasAncestor("del", p)) sb.append(c.textContent)
                "tab" -> if (c.parentNode?.local == "r") sb.append('\t')
                "br", "cr" -> sb.append('\n')
                "pPr", "rPr", "del", "txbxContent" -> {}
                else -> walk(c)
            }
        }
        walk(p)
        return sb.toString()
    }

    private fun firstTextRun(p: Element): Element? = p.descendants("r").firstOrNull { it.kid("t") != null } ?: p.descendants("r").firstOrNull()

    private fun onOff(e: Element?): Boolean = e != null && (e.attr("val") ?: "1") !in setOf("0", "false", "off")

    private fun nonEditableReason(p: Element): String? {
        val blocked = listOf("drawing", "pict", "object", "fldChar", "instrText", "oMath", "AlternateContent", "fldSimple", "txbxContent")
        for (b in blocked) if (p.getElementsByTagNameNS("*", b).length > 0) return "그림·필드 등 개체가 포함된 문단"
        return null
    }

    override fun paragraphs(): List<EditPara> = paras.mapIndexed { i, p ->
        val rPr = firstTextRun(p)?.kid("rPr")
        val reason = nonEditableReason(p)
        EditPara(
            index = i, text = textOf(p), bold = onOff(rPr?.kid("b")), italic = onOff(rPr?.kid("i")),
            sizePt = rPr?.kid("sz")?.attr("val")?.toFloatOrNull()?.div(2),
            location = when { p.hasAncestor("tc") -> "표"; p.hasAncestor("txbxContent") -> "글상자"; else -> "본문" },
            editable = reason == null, reason = reason,
        )
    }

    private fun el(name: String) = doc.createElementNS(W, "w:$name")

    private fun setOnOff(rPr: Element, name: String, value: Boolean, wasOn: Boolean) {
        rPr.kids(name).forEach { it.removeSelf() }
        rPr.kids("${name}Cs").forEach { it.removeSelf() }
        if (value) orderedInsert(rPr, el(name), RPR_ORDER)
        else if (wasOn) orderedInsert(rPr, el(name).also { it.setAttributeNS(W, "w:val", "0") }, RPR_ORDER)
    }

    private fun buildRun(rPrTemplate: Element?, text: String, bold: Boolean, italic: Boolean, sizePt: Float?): Element {
        val r = el("r")
        val rPr = (rPrTemplate?.cloneNode(true) as? Element) ?: el("rPr")
        val wasBold = onOff(rPr.kid("b")); val wasItalic = onOff(rPr.kid("i"))
        setOnOff(rPr, "b", bold, wasBold)
        setOnOff(rPr, "i", italic, wasItalic)
        rPr.kids("sz").forEach { it.removeSelf() }
        rPr.kids("szCs").forEach { it.removeSelf() }
        if (sizePt != null) {
            val half = Math.round(sizePt * 2).toString()
            orderedInsert(rPr, el("sz").also { it.setAttributeNS(W, "w:val", half) }, RPR_ORDER)
            orderedInsert(rPr, el("szCs").also { it.setAttributeNS(W, "w:val", half) }, RPR_ORDER)
        }
        if (rPr.firstChild != null) r.appendChild(rPr)
        text.split('\n').forEachIndexed { li, line ->
            if (li > 0) r.appendChild(el("br"))
            line.split('\t').forEachIndexed { ti, seg ->
                if (ti > 0) r.appendChild(el("tab"))
                if (seg.isNotEmpty()) {
                    val t = el("t")
                    t.setAttributeNS(XML_NS, "xml:space", "preserve")
                    t.textContent = seg
                    r.appendChild(t)
                }
            }
        }
        return r
    }

    override fun update(index: Int, text: String, bold: Boolean, italic: Boolean, sizePt: Float?) {
        val p = paras[index]
        require(nonEditableReason(p) == null) { "이 문단은 편집할 수 없습니다" }
        val tmpl = firstTextRun(p)?.kid("rPr")
        val run = buildRun(tmpl, text, bold, italic, sizePt)
        p.kids().filter { it.local in CONTENT }.forEach { it.removeSelf() }
        p.appendChild(run)
        isModified = true
    }

    override fun insertAfter(index: Int, text: String) {
        val src = paras[index]
        val np = el("p")
        src.kid("pPr")?.let { pPr ->
            val c = pPr.cloneNode(true) as Element
            c.kids("sectPr").forEach { it.removeSelf() }
            np.appendChild(c)
        }
        val tmpl = firstTextRun(src)?.kid("rPr")
        val bold = onOff(tmpl?.kid("b")); val italic = onOff(tmpl?.kid("i"))
        np.appendChild(buildRun(tmpl, text, bold, italic, tmpl?.kid("sz")?.attr("val")?.toFloatOrNull()?.div(2)))
        src.parentNode.insertBefore(np, src.nextSibling)
        isModified = true
        refresh()
    }

    override fun delete(index: Int): DeleteResult {
        val p = paras[index]
        if (p.kid("pPr")?.kid("sectPr") != null) return DeleteResult.NOT_ALLOWED
        if (nonEditableReason(p) != null) return DeleteResult.NOT_ALLOWED
        val parent = p.parentNode as Element
        val siblings = parent.kids("p")
        if (parent.local in setOf("tc", "txbxContent", "sdtContent") && siblings.size <= 1) {
            p.kids().filter { it.local in CONTENT }.forEach { it.removeSelf() }
            isModified = true
            return DeleteResult.CLEARED
        }
        p.removeSelf()
        isModified = true
        refresh()
        return DeleteResult.DELETED
    }

    override fun save(out: OutputStream) {
        pkg.put(part, Xml.serialize(doc))
        pkg.writeTo(out)
    }

    override fun close() = pkg.close()

    companion object {
        const val W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
        const val XML_NS = "http://www.w3.org/XML/1998/namespace"
        /** 텍스트를 담는 인라인 요소 (책갈피·메모 범위 표시는 보존) */
        private val CONTENT = setOf("r", "hyperlink", "ins", "del", "smartTag", "proofErr", "customXml", "sdt", "moveFrom", "moveTo")
        /** CT_RPr 자식 순서 (Word 는 순서가 틀리면 파일을 손상된 것으로 볼 수 있음) */
        val RPR_ORDER = listOf(
            "rStyle", "rFonts", "b", "bCs", "i", "iCs", "caps", "smallCaps", "strike", "dstrike", "outline", "shadow",
            "emboss", "imprint", "noProof", "snapToGrid", "vanish", "webHidden", "color", "spacing", "w", "kern", "position",
            "sz", "szCs", "highlight", "u", "effect", "bdr", "shd", "fitText", "vertAlign", "rtl", "cs", "em", "lang",
            "eastAsianLayout", "specVanish", "oMath",
        )
    }
}

package com.modudoc.core.edit

import com.modudoc.core.DocFormat
import com.modudoc.core.hwpx.HwpxPackage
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
import org.w3c.dom.Node
import java.io.File
import java.io.OutputStream

/**
 * HWPX 문단 편집. section*.xml 과 header.xml(글자 모양 추가)을 DOM 으로 수정한다.
 * 편집한 문단의 줄 배치 캐시(linesegarray)는 제거해 한컴오피스가 다시 계산하도록 한다.
 */
class HwpxParagraphDocument(file: File) : ParagraphDocument {
    override val format = DocFormat.HWPX
    private val pkg = ZipPackage(file)
    private val sectionParts = HwpxPackage.sectionParts(pkg)
    private val sections: List<Document> = sectionParts.map { pkg.xml(it) ?: error("구역 파일을 읽을 수 없음: $it") }
    private val headerPart = "Contents/header.xml"
    private val header: Document = pkg.xml(headerPart) ?: error("Contents/header.xml 이 없습니다")
    private val charPrById = HashMap<String, Element>()
    private var paras: List<Pair<Int, Element>> = emptyList()
    private val dirtySections = HashSet<Int>()
    private var headerDirty = false
    override val isModified get() = dirtySections.isNotEmpty() || headerDirty

    init {
        header.documentElement.descendants("charPr").forEach { c -> c.attr("id")?.let { charPrById[it] = c } }
        refresh()
    }

    private fun refresh() {
        paras = sections.flatMapIndexed { si, d -> d.documentElement.descendants("p").filter { it.local == "p" && it.namespaceURI?.contains("paragraph") != false }.map { si to it } }
    }

    private fun textOf(p: Element): String {
        val sb = StringBuilder()
        for (run in p.kids("run")) for (t in run.kids("t")) {
            var n: Node? = t.firstChild
            while (n != null) {
                if (n.nodeType == Node.TEXT_NODE || n.nodeType == Node.CDATA_SECTION_NODE) sb.append(n.nodeValue)
                else if (n is Element) when (n.local) {
                    "tab" -> sb.append('\t'); "lineBreak" -> sb.append('\n'); "nbSpace", "fwSpace" -> sb.append(' '); "hyphen" -> sb.append('-')
                }
                n = n.nextSibling
            }
        }
        return sb.toString()
    }

    private fun nonEditableReason(p: Element): String? {
        for (run in p.kids("run")) for (c in run.kids()) {
            if (c.local !in ALLOWED_RUN_CHILDREN) return "표·그림·도형 등 개체가 포함된 문단"
        }
        return null
    }

    private fun firstCharPr(p: Element): Element? {
        val runs = p.kids("run")
        val withText = runs.firstOrNull { it.kid("t") != null } ?: runs.firstOrNull()
        return withText?.attr("charPrIDRef")?.let { charPrById[it] }
    }

    override fun paragraphs(): List<EditPara> = paras.mapIndexed { i, (_, p) ->
        val cp = firstCharPr(p)
        val reason = nonEditableReason(p)
        EditPara(
            i, textOf(p), cp?.kid("bold") != null, cp?.kid("italic") != null, cp?.attr("height")?.toFloatOrNull()?.div(100),
            location = when { p.hasAncestor("tc") -> "표"; p.hasAncestor("drawText") -> "글상자"; else -> "본문" },
            editable = reason == null, reason = reason,
        )
    }

    /** 서식이 다르면 기존 글자 모양을 복제해 새 charPr 을 만들고 그 id 를 반환 */
    private fun charPrFor(base: Element?, bold: Boolean, italic: Boolean, sizePt: Float?): String? {
        if (base == null) return null
        val baseId = base.attr("id")
        val curBold = base.kid("bold") != null
        val curItalic = base.kid("italic") != null
        val curSize = base.attr("height")?.toIntOrNull()
        val newSize = sizePt?.let { Math.round(it * 100) }
        if (curBold == bold && curItalic == italic && (newSize == null || newSize == curSize)) return baseId
        // 동일 조건의 charPr 이 이미 있으면 재사용
        val clone = base.cloneNode(true) as Element
        val newId = ((charPrById.keys.mapNotNull { it.toIntOrNull() }.maxOrNull() ?: 0) + 1).toString()
        clone.setAttribute("id", newId)
        if (newSize != null) clone.setAttribute("height", newSize.toString())
        clone.kids("bold").forEach { it.removeSelf() }
        clone.kids("italic").forEach { it.removeSelf() }
        val ns = base.namespaceURI
        val prefix = base.prefix?.let { "$it:" } ?: ""
        if (italic) orderedInsert(clone, header.createElementNS(ns, "${prefix}italic"), CHARPR_ORDER)
        if (bold) orderedInsert(clone, header.createElementNS(ns, "${prefix}bold"), CHARPR_ORDER)
        val parent = base.parentNode as Element
        parent.appendChild(clone)
        parent.attr("itemCnt")?.let { parent.setAttribute("itemCnt", parent.kids("charPr").size.toString()) }
        charPrById[newId] = clone
        headerDirty = true
        return newId
    }

    private fun fillText(t: Element, text: String) {
        val ns = t.namespaceURI
        val prefix = t.prefix?.let { "$it:" } ?: ""
        text.split('\n').forEachIndexed { li, line ->
            if (li > 0) t.appendChild(t.ownerDocument.createElementNS(ns, "${prefix}lineBreak"))
            line.split('\t').forEachIndexed { ti, seg ->
                if (ti > 0) t.appendChild(t.ownerDocument.createElementNS(ns, "${prefix}tab"))
                if (seg.isNotEmpty()) t.appendChild(t.ownerDocument.createTextNode(seg))
            }
        }
    }

    override fun update(index: Int, text: String, bold: Boolean, italic: Boolean, sizePt: Float?) {
        val (si, p) = paras[index]
        require(nonEditableReason(p) == null) { "이 문단은 편집할 수 없습니다" }
        val newCharPr = charPrFor(firstCharPr(p), bold, italic, sizePt)
        val runs = p.kids("run")
        runs.forEach { r -> r.kids("t").forEach { it.removeSelf() } }
        val target = runs.firstOrNull() ?: p.ownerDocument.createElementNS(p.namespaceURI, qn(p, "run")).also { p.insertBefore(it, p.kid("linesegarray")) }
        newCharPr?.let { target.setAttribute("charPrIDRef", it) }
        val t = p.ownerDocument.createElementNS(p.namespaceURI, qn(p, "t"))
        fillText(t, text)
        target.appendChild(t)
        p.kids("run").drop(1).filter { it.firstChild == null }.forEach { it.removeSelf() }
        p.kids("linesegarray").forEach { it.removeSelf() }
        dirtySections.add(si)
    }

    override fun insertAfter(index: Int, text: String) {
        val (si, src) = paras[index]
        val d = src.ownerDocument
        val np = d.createElementNS(src.namespaceURI, src.nodeName)
        for (a in listOf("paraPrIDRef", "styleIDRef")) src.attr(a)?.let { np.setAttribute(a, it) }
        np.setAttribute("id", "0"); np.setAttribute("pageBreak", "0"); np.setAttribute("columnBreak", "0"); np.setAttribute("merged", "0")
        val run = d.createElementNS(src.namespaceURI, qn(src, "run"))
        run.setAttribute("charPrIDRef", firstCharPr(src)?.attr("id") ?: "0")
        val t = d.createElementNS(src.namespaceURI, qn(src, "t"))
        fillText(t, text)
        run.appendChild(t); np.appendChild(run)
        src.parentNode.insertBefore(np, src.nextSibling)
        dirtySections.add(si)
        refresh()
    }

    override fun delete(index: Int): DeleteResult {
        val (si, p) = paras[index]
        if (nonEditableReason(p) != null) return DeleteResult.NOT_ALLOWED
        if (p.kids("run").any { r -> r.kid("secPr") != null || r.kid("ctrl") != null }) return DeleteResult.NOT_ALLOWED
        val parent = p.parentNode as Element
        if (parent.kids("p").size <= 1) {
            p.kids("run").forEach { r -> r.kids("t").forEach { it.removeSelf() } }
            dirtySections.add(si)
            return DeleteResult.CLEARED
        }
        p.removeSelf()
        dirtySections.add(si)
        refresh()
        return DeleteResult.DELETED
    }

    override fun save(out: OutputStream) {
        for (si in dirtySections) pkg.put(sectionParts[si], Xml.serialize(sections[si]))
        if (headerDirty) pkg.put(headerPart, Xml.serialize(header))
        // 미리보기 텍스트(Preview/PrvText.txt)는 원본 그대로 두어도 문서 열기에는 영향 없음
        pkg.writeTo(out)
    }

    override fun close() = pkg.close()

    private fun qn(ctx: Element, local: String) = ctx.prefix?.let { "$it:$local" } ?: local

    companion object {
        private val ALLOWED_RUN_CHILDREN = setOf("t", "secPr", "ctrl", "fieldBegin", "fieldEnd", "markpenBegin", "markpenEnd", "titleMark")
        private val CHARPR_ORDER = listOf(
            "fontRef", "ratio", "spacing", "relSz", "offset", "italic", "bold", "underline", "strikeout", "outline",
            "shadow", "emboss", "engrave", "supscript", "subscript",
        )
    }
}

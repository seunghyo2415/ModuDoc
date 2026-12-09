package com.modudoc.core.edit

import com.modudoc.core.DocFormat
import kr.dogfoot.hwplib.`object`.HWPFile
import kr.dogfoot.hwplib.`object`.bodytext.ParagraphListInterface
import kr.dogfoot.hwplib.`object`.bodytext.control.ControlTable
import kr.dogfoot.hwplib.`object`.bodytext.control.ControlType
import kr.dogfoot.hwplib.`object`.bodytext.control.gso.ControlRectangle
import kr.dogfoot.hwplib.`object`.bodytext.paragraph.Paragraph
import kr.dogfoot.hwplib.`object`.bodytext.paragraph.text.HWPCharControlExtend
import kr.dogfoot.hwplib.`object`.bodytext.paragraph.text.HWPCharType
import kr.dogfoot.hwplib.reader.HWPReader
import kr.dogfoot.hwplib.writer.HWPWriter
import java.io.File
import java.io.OutputStream

/**
 * HWP(5.0) 문단 편집 — hwplib 객체 모델을 수정한 뒤 HWPWriter 로 저장.
 * 편집 가능: 개체(표·그림 등)가 없는 문단(구역/단 정의만 있는 첫 문단 포함).
 * 줄 배치 정보(LineSeg)는 첫 줄만 남겨 한글이 다시 계산하게 한다.
 */
class HwpParagraphDocument(file: File) : ParagraphDocument {
    override val format = DocFormat.HWP
    private val hwp: HWPFile = HWPReader.fromFile(file)

    private class Ref(val list: ParagraphListInterface, val index: Int, val location: String) {
        val p: Paragraph get() = list.getParagraph(index)
    }

    private var refs: List<Ref> = emptyList()
    override var isModified = false
        private set

    init { refresh() }

    private fun refresh() {
        val out = ArrayList<Ref>()
        fun walk(list: ParagraphListInterface, loc: String) {
            for (i in 0 until list.paragraphCount) {
                out.add(Ref(list, i, loc))
                val p = list.getParagraph(i)
                p.controlList?.forEach { c ->
                    when (c) {
                        is ControlTable -> c.rowList.forEach { row -> row.cellList.forEach { cell -> walk(cell.paragraphList, "표") } }
                        is ControlRectangle -> c.textBox?.paragraphList?.let { walk(it, "글상자") }
                    }
                }
            }
        }
        hwp.bodyText.sectionList.forEach { walk(it, "본문") }
        refs = out
    }

    private fun textOf(p: Paragraph): String {
        val t = p.text ?: return ""
        val sb = StringBuilder()
        for (ch in t.charList) when (ch.type) {
            HWPCharType.Normal -> if (ch.code != 13) sb.append(ch.code.toChar())
            HWPCharType.ControlChar -> if (ch.code == 10) sb.append('\n')
            HWPCharType.ControlInline -> if (ch.code == 9) sb.append('\t')
            else -> {}
        }
        return sb.toString()
    }

    private fun nonEditableReason(p: Paragraph): String? {
        val ok = setOf(ControlType.SectionDefine, ControlType.ColumnDefine)
        if (p.controlList?.any { it.type !in ok } == true) return "표·그림·도형 등 개체가 포함된 문단"
        if (p.text?.charList?.any { it.type == HWPCharType.ControlInline && it.code != 9 } == true) return "필드·책갈피 등이 포함된 문단"
        return null
    }

    private fun shapeIdOf(p: Paragraph): Int = p.charShape?.positonShapeIdPairList?.firstOrNull()?.shapeId?.toInt() ?: 0

    override fun paragraphs(): List<EditPara> = refs.mapIndexed { i, r ->
        val p = r.p
        val cs = hwp.docInfo.charShapeList.getOrNull(shapeIdOf(p))
        val reason = nonEditableReason(p)
        EditPara(
            i, textOf(p), cs?.property?.isBold ?: false, cs?.property?.isItalic ?: false,
            cs?.baseSize?.takeIf { it > 0 }?.let { it / 100f }, r.location, reason == null, reason,
        )
    }

    /** 필요하면 글자 모양을 복제해 새 id 를 만든다 */
    private fun charShapeFor(baseId: Int, bold: Boolean, italic: Boolean, sizePt: Float?): Int {
        val list = hwp.docInfo.charShapeList
        val base = list.getOrNull(baseId) ?: return baseId
        val size = sizePt?.let { Math.round(it * 100) }
        if (base.property.isBold == bold && base.property.isItalic == italic && (size == null || size == base.baseSize)) return baseId
        val clone = base.clone()
        clone.property.isBold = bold
        clone.property.isItalic = italic
        if (size != null) clone.baseSize = size
        list.add(clone)
        hwp.docInfo.idMappings.charShapeCount = list.size
        return list.size - 1
    }

    private fun writeText(p: Paragraph, text: String, shapeId: Int) {
        val keepExt = p.text?.charList?.filterIsInstance<HWPCharControlExtend>() ?: emptyList()
        p.deleteText()
        p.createText()
        val t = p.text
        for (e in keepExt) {
            if (e.isSectionDefine) t.addExtendCharForSectionDefine()
            else if (e.isColumnDefine) t.addExtendCharForColumnDefine()
        }
        // 탭/줄바꿈은 HWP 제어 문자 대신 공백으로 단순화(구조 손상 방지)
        val clean = text.replace('\t', ' ').replace("\r\n", "\n").replace('\n', ' ')
        // 문단 끝 문자(13)까지 포함해야 한다
        t.addString(clean + "\r")
        p.header.characterCount = t.charSize.toLong()

        p.deleteCharShape()
        p.createCharShape()
        p.charShape.addParaCharShape(0, shapeId.toLong())
        p.header.charShapeCount = 1

        p.deleteRangeTag()
        p.header.rangeTagCount = 0

        p.lineSeg?.lineSegItemList?.let { items ->
            while (items.size > 1) items.removeAt(items.size - 1)
            items.firstOrNull()?.textStartPosition = 0
        }
        p.header.lineAlignCount = p.lineSeg?.lineSegItemList?.size ?: 0
    }

    override fun update(index: Int, text: String, bold: Boolean, italic: Boolean, sizePt: Float?) {
        val p = refs[index].p
        require(nonEditableReason(p) == null) { "이 문단은 편집할 수 없습니다" }
        writeText(p, text, charShapeFor(shapeIdOf(p), bold, italic, sizePt))
        isModified = true
    }

    override fun insertAfter(index: Int, text: String) {
        val ref = refs[index]
        val src = ref.p
        val np = ref.list.insertNewParagraph(ref.index + 1)
        np.header.paraShapeId = src.header.paraShapeId
        np.header.styleId = src.header.styleId
        np.header.divideSort.value = 0
        np.header.instanceID = 0
        np.header.isMergedByTrack = 0
        np.createLineSeg()
        val srcSeg = src.lineSeg?.lineSegItemList?.firstOrNull()
        val seg = np.lineSeg.addNewLineSegItem()
        if (srcSeg != null) {
            seg.lineHeight = srcSeg.lineHeight; seg.textPartHeight = srcSeg.textPartHeight
            seg.distanceBaseLineToLineVerticalPosition = srcSeg.distanceBaseLineToLineVerticalPosition
            seg.lineSpace = srcSeg.lineSpace; seg.segmentWidth = srcSeg.segmentWidth
            seg.startPositionFromColumn = srcSeg.startPositionFromColumn
            seg.lineVerticalPosition = srcSeg.lineVerticalPosition
            seg.tag.value = srcSeg.tag.value
        } else {
            seg.lineHeight = 1000; seg.textPartHeight = 1000; seg.distanceBaseLineToLineVerticalPosition = 850; seg.lineSpace = 600
            seg.segmentWidth = 42520; seg.tag.setFirstSegmentAtLine(true); seg.tag.setLastSegmentAtLine(true)
        }
        writeText(np, text, shapeIdOf(src))
        fixLastInList(ref.list)
        isModified = true
        refresh()
    }

    private fun fixLastInList(list: ParagraphListInterface) {
        val n = list.paragraphCount
        for (i in 0 until n) list.getParagraph(i).header.isLastInList = i == n - 1
    }

    override fun delete(index: Int): DeleteResult {
        val ref = refs[index]
        val p = ref.p
        if (nonEditableReason(p) != null || !p.controlList.isNullOrEmpty()) return DeleteResult.NOT_ALLOWED
        if (ref.list.paragraphCount <= 1) {
            writeText(p, "", shapeIdOf(p))
            isModified = true
            return DeleteResult.CLEARED
        }
        ref.list.deleteParagraph(ref.index)
        fixLastInList(ref.list)
        isModified = true
        refresh()
        return DeleteResult.DELETED
    }

    override fun save(out: OutputStream) = HWPWriter.toStream(hwp, out)

    override fun close() {}
}

package com.modudoc.core.edit

import com.modudoc.core.DocFormat
import java.io.File
import java.io.OutputStream

/** 편집 화면에 보여줄 문단 하나 */
data class EditPara(
    val index: Int,
    val text: String,
    val bold: Boolean,
    val italic: Boolean,
    val sizePt: Float?,
    /** "본문", "표", "글상자" */
    val location: String,
    val editable: Boolean,
    val reason: String? = null,
)

enum class DeleteResult { DELETED, CLEARED, NOT_ALLOWED }

/**
 * 문단 단위 기본 편집 인터페이스 (DOCX / HWPX / HWP 공통).
 * 원본 구조를 최대한 보존하고, 수정한 문단만 바꾼다.
 */
interface ParagraphDocument : AutoCloseable {
    val format: DocFormat
    val isModified: Boolean
    fun paragraphs(): List<EditPara>
    /** 문단 텍스트와 서식(문단 전체에 적용) 변경 */
    fun update(index: Int, text: String, bold: Boolean, italic: Boolean, sizePt: Float?)
    /** [index] 문단 뒤에 같은 모양의 새 문단 추가 */
    fun insertAfter(index: Int, text: String)
    fun delete(index: Int): DeleteResult
    /** 원본 형식 그대로 저장 */
    fun save(out: OutputStream)

    companion object {
        fun open(file: File, format: DocFormat): ParagraphDocument = when (format) {
            DocFormat.DOCX -> DocxParagraphDocument(file)
            DocFormat.HWPX -> HwpxParagraphDocument(file)
            DocFormat.HWP -> HwpParagraphDocument(file)
            else -> throw IllegalArgumentException("문단 편집을 지원하지 않는 형식: ${format.label}")
        }
    }
}

/** 형제 요소 순서가 스키마로 정해진 경우, 순서에 맞는 위치에 삽입하기 위한 도우미 */
internal fun orderedInsert(parent: org.w3c.dom.Element, child: org.w3c.dom.Element, order: List<String>) {
    val idx = order.indexOf(child.localName ?: child.nodeName.substringAfter(':'))
    var n = parent.firstChild
    while (n != null) {
        if (n is org.w3c.dom.Element) {
            val i = order.indexOf(n.localName ?: n.nodeName.substringAfter(':'))
            if (i > idx && idx >= 0) { parent.insertBefore(child, n); return }
        }
        n = n.nextSibling
    }
    parent.appendChild(child)
}

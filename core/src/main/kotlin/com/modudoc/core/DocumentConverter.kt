package com.modudoc.core

import com.modudoc.core.docx.DocxToHtml
import com.modudoc.core.hwp.HwpToHtml
import com.modudoc.core.hwpx.HwpxToHtml
import com.modudoc.core.pptx.PptxToHtml
import com.modudoc.core.txt.TextReader
import com.modudoc.core.util.HtmlResult
import com.modudoc.core.util.ImageSink
import com.modudoc.core.util.Progress
import com.modudoc.core.xlsx.XlsxToHtml
import java.io.File
import java.security.MessageDigest

/**
 * 모든 문서 형식 -> HTML 변환 진입점.
 * 이미지는 [outDir] 에 파일로 저장하고 HTML 에서는 상대 경로로 참조한다(큰 문서도 메모리 절약).
 */
object DocumentConverter {
    fun toHtml(file: File, format: DocFormat, title: String, outDir: File, progress: Progress = Progress.NONE): HtmlResult {
        outDir.mkdirs()
        val sink = dirImageSink(outDir)
        return when (format) {
            DocFormat.DOCX -> DocxToHtml(sink).convert(file, title, progress)
            DocFormat.XLSX -> XlsxToHtml().convert(file, title, progress)
            DocFormat.PPTX -> PptxToHtml(sink).convert(file, title, progress)
            DocFormat.HWP -> HwpToHtml(sink).convert(file, title, progress)
            DocFormat.HWPX -> HwpxToHtml(sink).convert(file, title, progress)
            DocFormat.TXT -> TextReader.toHtml(file, title)
            else -> throw IllegalArgumentException("HTML 로 변환할 수 없는 형식입니다: ${format.label}")
        }
    }

    /** 같은 이미지는 한 번만 저장 (내용 해시 기반 파일명) */
    fun dirImageSink(dir: File) = ImageSink { name, bytes ->
        val ext = name.substringAfterLast('.', "bin").lowercase().filter { it.isLetterOrDigit() }.take(5)
        val hash = MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }.take(16)
        val fileName = "img_$hash.$ext"
        val f = File(dir, fileName)
        if (!f.exists()) f.writeBytes(bytes)
        fileName
    }
}

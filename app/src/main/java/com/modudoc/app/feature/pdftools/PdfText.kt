package com.modudoc.app.feature.pdftools

import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object PdfText {
    /** PDF 의 텍스트 레이어 추출 (스캔 PDF 는 텍스트가 없으므로 OCR 필요) */
    suspend fun extract(file: File, password: String? = null, maxChars: Int = 2_000_000): String = withContext(Dispatchers.IO) {
        PDDocument.load(file, password ?: "", MemoryUsageSetting.setupTempFileOnly()).use { doc ->
            val text = PDFTextStripper().apply { sortByPosition = true }.getText(doc)
            if (text.length > maxChars) text.substring(0, maxChars) else text
        }
    }
}

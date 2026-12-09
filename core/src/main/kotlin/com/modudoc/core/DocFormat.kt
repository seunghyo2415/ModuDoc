package com.modudoc.core

import java.io.File

/** 앱이 다루는 문서 형식 */
enum class DocFormat(val label: String, val extensions: List<String>, val mime: String) {
    HWP("한글", listOf("hwp"), "application/x-hwp"),
    HWPX("한글(HWPX)", listOf("hwpx"), "application/hwp+zip"),
    DOCX("워드", listOf("docx"), "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    XLSX("엑셀", listOf("xlsx"), "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    PPTX("파워포인트", listOf("pptx"), "application/vnd.openxmlformats-officedocument.presentationml.presentation"),
    PDF("PDF", listOf("pdf"), "application/pdf"),
    TXT("텍스트", listOf("txt", "text", "log", "csv", "md"), "text/plain"),
    IMAGE("이미지", listOf("jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "bmp"), "image/*"),
    UNKNOWN("알 수 없음", emptyList(), "application/octet-stream");

    /** WebView(HTML) 변환으로 보여주는 형식인지 */
    val isHtmlRendered: Boolean get() = this in setOf(HWP, HWPX, DOCX, XLSX, PPTX, TXT)

    /** 기본 편집을 지원하는 형식인지 */
    val isEditable: Boolean get() = this in setOf(HWP, HWPX, DOCX, XLSX, TXT)

    companion object {
        fun fromName(name: String?): DocFormat {
            val ext = name?.substringAfterLast('.', "")?.lowercase() ?: return UNKNOWN
            return entries.firstOrNull { ext in it.extensions } ?: UNKNOWN
        }

        fun fromMime(mime: String?): DocFormat {
            if (mime == null) return UNKNOWN
            if (mime.startsWith("image/")) return IMAGE
            if (mime.startsWith("text/")) return TXT
            return when (mime) {
                "application/pdf" -> PDF
                "application/x-hwp", "application/haansofthwp", "application/vnd.hancom.hwp" -> HWP
                "application/hwp+zip", "application/vnd.hancom.hwpx", "application/haansofthwpx" -> HWPX
                DOCX.mime -> DOCX
                XLSX.mime -> XLSX
                PPTX.mime -> PPTX
                else -> UNKNOWN
            }
        }

        /** 파일 시그니처(매직 바이트)로 형식 추정 — 확장자가 없거나 틀린 경우 대비 */
        fun sniff(file: File): DocFormat {
            val head = ByteArray(8)
            val n = file.inputStream().use { it.read(head) }
            if (n < 4) return UNKNOWN
            fun startsWith(vararg b: Int) = b.indices.all { head[it] == b[it].toByte() }
            return when {
                startsWith(0x25, 0x50, 0x44, 0x46) -> PDF
                startsWith(0xD0, 0xCF, 0x11, 0xE0) -> HWP // OLE2 (HWP 5.0)
                startsWith(0x89, 0x50, 0x4E, 0x47) || startsWith(0xFF, 0xD8, 0xFF) -> IMAGE
                startsWith(0x50, 0x4B, 0x03, 0x04) -> sniffZip(file)
                else -> UNKNOWN
            }
        }

        private fun sniffZip(file: File): DocFormat = try {
            java.util.zip.ZipFile(file).use { z ->
                when {
                    z.getEntry("word/document.xml") != null -> DOCX
                    z.getEntry("xl/workbook.xml") != null -> XLSX
                    z.getEntry("ppt/presentation.xml") != null -> PPTX
                    z.getEntry("Contents/content.hpf") != null || z.getEntry("Contents/section0.xml") != null -> HWPX
                    else -> UNKNOWN
                }
            }
        } catch (e: Exception) { UNKNOWN }
    }
}

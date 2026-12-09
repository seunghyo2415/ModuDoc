package com.modudoc.app

import android.net.Uri

/** 화면 경로 */
object Routes {
    const val HOME = "home"
    const val VIEWER = "viewer?uri={uri}"
    const val EDITOR = "editor?uri={uri}"
    const val IMAGES_TO_PDF = "images_to_pdf"
    const val PDF_TO_IMAGES = "pdf_to_images?uri={uri}"
    const val PDF_TOOLS = "pdf_tools?uri={uri}"
    const val SCAN = "scan"
    const val OCR = "ocr?uri={uri}"
    const val ANNOTATE = "annotate?uri={uri}"
    const val BATCH = "batch"
    const val LABEL_PHOTO = "label_photo"

    private fun enc(u: String?) = Uri.encode(u ?: "")
    fun viewer(uri: String) = "viewer?uri=${enc(uri)}"
    fun editor(uri: String) = "editor?uri=${enc(uri)}"
    fun pdfToImages(uri: String? = null) = "pdf_to_images?uri=${enc(uri)}"
    fun pdfTools(uri: String? = null) = "pdf_tools?uri=${enc(uri)}"
    fun ocr(uri: String? = null) = "ocr?uri=${enc(uri)}"
    fun annotate(uri: String) = "annotate?uri=${enc(uri)}"
}

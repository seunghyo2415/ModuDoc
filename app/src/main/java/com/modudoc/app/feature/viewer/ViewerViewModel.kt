package com.modudoc.app.feature.viewer

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.modudoc.app.data.DocumentOpener
import com.modudoc.app.data.FileAccess
import com.modudoc.app.data.OpenedDoc
import com.modudoc.app.data.RecentStore
import com.modudoc.app.feature.convert.HtmlPdfExporter
import com.modudoc.app.feature.imagepdf.ImagePdfMaker
import com.modudoc.app.feature.pdftools.PdfText
import com.modudoc.app.ui.components.Busy
import com.modudoc.core.DocFormat
import com.modudoc.core.DocumentConverter
import com.modudoc.core.util.Html
import com.modudoc.core.util.HtmlResult
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface ViewerContent {
    data object Loading : ViewerContent
    data class Error(val message: String) : ViewerContent
    data class NeedPassword(val wrong: Boolean) : ViewerContent
    data class Pdf(val pages: PdfPages) : ViewerContent
    data class Image(val file: File) : ViewerContent
    data class Web(val htmlFile: File, val result: HtmlResult) : ViewerContent
}

class ViewerViewModel(app: Application) : AndroidViewModel(app) {
    val content = MutableStateFlow<ViewerContent>(ViewerContent.Loading)
    val busy = MutableStateFlow<Busy?>(Busy("파일을 여는 중…", 0f))
    val message = MutableStateFlow<String?>(null)
    val favorite = MutableStateFlow(false)
    /** 자동 PDF 저장이 불가능한 기기에서 시스템 인쇄 화면으로 대체 */
    val fallbackPrint = MutableStateFlow<File?>(null)
    var doc: OpenedDoc? = null
        private set
    /** 암호가 풀린 PDF 사본 (암호 PDF 열람 시) */
    private var decryptedPdf: File? = null
    private var pdfPassword: String? = null
    private var started = false

    fun start(uri: String) {
        if (started) return
        started = true
        viewModelScope.launch {
            try {
                val d = DocumentOpener.open(getApplication(), uri) { p -> busy.value = Busy("파일을 여는 중…", p) }
                doc = d
                favorite.value = RecentStore(getApplication()).files.map { l -> l.firstOrNull { it.uri == uri }?.favorite == true }.first()
                when {
                    d.format == DocFormat.PDF -> openPdf(d.file)
                    d.format == DocFormat.IMAGE -> content.value = ViewerContent.Image(d.file)
                    d.format.isHtmlRendered -> convertToHtml(d)
                    else -> content.value = ViewerContent.Error("지원하지 않는 파일 형식입니다.\n(${d.name})\n\n지원 형식: HWP, HWPX, DOCX, XLSX, PPTX, PDF, TXT, 이미지")
                }
            } catch (e: Throwable) {
                content.value = ViewerContent.Error(e.message ?: e.javaClass.simpleName)
            } finally {
                busy.value = null
            }
        }
    }

    private suspend fun openPdf(file: File) {
        busy.value = Busy("PDF를 여는 중…")
        content.value = withContext(Dispatchers.IO) {
            try { ViewerContent.Pdf(PdfPages(file)) } catch (e: SecurityException) { ViewerContent.NeedPassword(false) }
        }
    }

    fun unlock(password: String) {
        val d = doc ?: return
        viewModelScope.launch {
            busy.value = Busy("암호를 확인하는 중…")
            try {
                val out = File(d.file.parentFile, "unlocked_" + d.file.name)
                withContext(Dispatchers.IO) {
                    PDDocument.load(d.file, password, MemoryUsageSetting.setupTempFileOnly()).use { pd ->
                        pd.isAllSecurityToBeRemoved = true
                        pd.save(out)
                    }
                }
                decryptedPdf = out
                pdfPassword = password
                openPdf(out)
            } catch (e: InvalidPasswordException) {
                content.value = ViewerContent.NeedPassword(true)
            } catch (e: Throwable) {
                content.value = ViewerContent.Error("PDF를 열 수 없습니다: ${e.message}")
            } finally { busy.value = null }
        }
    }

    private suspend fun convertToHtml(d: OpenedDoc) {
        busy.value = Busy("문서를 변환하는 중…", 0f)
        val dir = File(getApplication<Application>().cacheDir, "html/" + d.file.parentFile!!.name).apply { mkdirs() }
        val result = withContext(Dispatchers.Default) {
            DocumentConverter.toHtml(d.file, d.format, d.name, dir) { p -> busy.value = Busy("문서를 변환하는 중…", p) }
        }
        val html = File(dir, "index.html")
        withContext(Dispatchers.IO) { html.writeText(result.html) }
        content.value = ViewerContent.Web(html, result)
    }

    /** 현재 문서를 PDF 파일로 만든다 (캐시에 생성 후 반환) */
    suspend fun buildPdf(): File {
        val d = doc ?: error("문서가 없습니다")
        val out = File(getApplication<Application>().cacheDir, "export/${FileAccess.baseName(d.name)}.pdf").apply { parentFile?.mkdirs() }
        when (val c = content.value) {
            is ViewerContent.Web -> HtmlPdfExporter.export(getApplication(), c.htmlFile, out, c.result.pageSizeMm)
            is ViewerContent.Image -> ImagePdfMaker.make(getApplication(), listOf(Uri.fromFile(c.file)), out, ImagePdfMaker.Options()) { }
            is ViewerContent.Pdf -> withContext(Dispatchers.IO) { (decryptedPdf ?: d.file).copyTo(out, overwrite = true) }
            else -> error("PDF로 저장할 수 없습니다")
        }
        return out
    }

    fun savePdfTo(dest: Uri) = viewModelScope.launch {
        busy.value = Busy("PDF로 변환하는 중…")
        try {
            val pdf = buildPdf()
            FileAccess.writeFileToUri(getApplication(), pdf, dest)
            message.value = "PDF로 저장했습니다."
        } catch (e: HtmlPdfExporter.ExportException) {
            (content.value as? ViewerContent.Web)?.let { fallbackPrint.value = it.htmlFile }
            message.value = e.message
        } catch (e: Throwable) {
            message.value = "저장 실패: ${e.message}"
        } finally { busy.value = null }
    }

    fun sharePdf(onReady: (File) -> Unit) = viewModelScope.launch {
        busy.value = Busy("공유할 PDF를 만드는 중…")
        try { onReady(buildPdf()) } catch (e: HtmlPdfExporter.ExportException) {
            (content.value as? ViewerContent.Web)?.let { fallbackPrint.value = it.htmlFile }
            message.value = e.message
        } catch (e: Throwable) { message.value = "실패: ${e.message}" } finally { busy.value = null }
    }

    /** 문서 평문 (읽어주기용) */
    suspend fun plainText(): String = when (val c = content.value) {
        is ViewerContent.Web -> withContext(Dispatchers.Default) { Html.toPlainText(c.result.html) }
        is ViewerContent.Pdf -> PdfText.extract(decryptedPdf ?: doc!!.file, null)
        else -> ""
    }

    fun toggleFavorite() = viewModelScope.launch {
        val d = doc ?: return@launch
        favorite.value = !favorite.value
        RecentStore(getApplication()).setFavorite(d.uri.toString(), favorite.value)
    }

    suspend fun searchPdf(q: String): List<Int>? = (content.value as? ViewerContent.Pdf)?.pages?.search(q)

    override fun onCleared() {
        (content.value as? ViewerContent.Pdf)?.pages?.close()
        super.onCleared()
    }
}

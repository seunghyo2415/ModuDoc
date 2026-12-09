package com.modudoc.app.feature.convert

import android.annotation.SuppressLint
import android.content.Context
import android.print.PdfPrinter
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** HTML(문서 변환 결과) → PDF. 화면에 보이지 않는 WebView 로 Chromium 인쇄 엔진을 사용 */
object HtmlPdfExporter {

    class ExportException(message: String) : Exception(message)

    fun attributesFor(pageSizeMm: Pair<Double, Double>?): PrintAttributes {
        val media = if (pageSizeMm == null) PrintAttributes.MediaSize.ISO_A4 else {
            val (w, h) = pageSizeMm
            val wm = (w / 25.4 * 1000).toInt(); val hm = (h / 25.4 * 1000).toInt()
            when {
                kotlin.math.abs(w - 210) < 2 && kotlin.math.abs(h - 297) < 2 -> PrintAttributes.MediaSize.ISO_A4
                kotlin.math.abs(w - 297) < 2 && kotlin.math.abs(h - 210) < 2 -> PrintAttributes.MediaSize.ISO_A4.asLandscape()
                else -> PrintAttributes.MediaSize("custom_${wm}x$hm", "문서 크기", wm, hm)
            }
        }
        return PrintAttributes.Builder()
            .setMediaSize(media)
            .setResolution(PrintAttributes.Resolution("pdf", "pdf", 300, 300))
            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
            .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
            .build()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun loadWebView(context: Context, html: File): WebView = suspendCancellableCoroutine { cont ->
        val wv = WebView(context)
        wv.settings.javaScriptEnabled = true
        @Suppress("DEPRECATION")
        wv.settings.allowFileAccess = true
        wv.layout(0, 0, 1240, 1754)
        wv.webViewClient = object : WebViewClient() {
            private var done = false
            override fun onPageFinished(view: WebView, url: String?) {
                if (done) return
                done = true
                // 이미지 디코딩/레이아웃이 끝나도록 잠깐 대기
                view.postDelayed({ if (cont.isActive) cont.resume(view) }, 400)
            }
        }
        wv.loadUrl("file://" + html.absolutePath)
        cont.invokeOnCancellation { wv.post { wv.destroy() } }
    }

    /** HTML 파일을 PDF 파일로 저장. 실패하면 ExportException */
    suspend fun export(context: Context, html: File, out: File, pageSizeMm: Pair<Double, Double>?) {
        withContext(Dispatchers.Main) {
            val wv = withTimeout(120_000) { loadWebView(context, html) }
            try {
                val adapter = wv.createPrintDocumentAdapter("modudoc")
                withTimeout(300_000) {
                    suspendCancellableCoroutine<Unit> { cont ->
                        try {
                            PdfPrinter(attributesFor(pageSizeMm)).print(adapter, out) { ok, err ->
                                if (ok) cont.resume(Unit) else cont.resumeWithException(ExportException(err ?: "PDF 생성 실패"))
                            }
                        } catch (t: Throwable) {
                            // 일부 기기에서 비공식 인쇄 콜백이 막힌 경우
                            cont.resumeWithException(ExportException("이 기기에서는 자동 PDF 저장을 지원하지 않습니다. 인쇄 화면에서 'PDF로 저장'을 선택해 주세요. (${t.javaClass.simpleName})"))
                        }
                    }
                }
            } finally {
                wv.destroy()
            }
        }
        if (!out.exists() || out.length() == 0L) throw ExportException("PDF 파일이 비어 있습니다")
    }

    /** 대체 경로: 시스템 인쇄 화면 열기 (사용자가 'PDF로 저장' 선택) */
    @SuppressLint("SetJavaScriptEnabled")
    fun printWithSystemDialog(context: Context, html: File, title: String, pageSizeMm: Pair<Double, Double>?) {
        val wv = WebView(context)
        wv.settings.javaScriptEnabled = true
        @Suppress("DEPRECATION")
        wv.settings.allowFileAccess = true
        wv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                val pm = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
                pm.print(title, view.createPrintDocumentAdapter(title), attributesFor(pageSizeMm))
            }
        }
        wv.loadUrl("file://" + html.absolutePath)
    }
}

package com.modudoc.app.feature.viewer

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import java.io.File

/** 검색 등 외부에서 WebView 를 조작하기 위한 핸들 */
class WebViewHandle {
    var webView: WebView? = null
    var onFindResult: ((active: Int, total: Int) -> Unit)? = null
    fun find(q: String) { if (q.isEmpty()) webView?.clearMatches() else webView?.findAllAsync(q) }
    fun next(forward: Boolean) = webView?.findNext(forward)
    fun clear() = webView?.clearMatches()
}

/** 변환된 HTML 문서 표시 — 핀치 확대/축소, 문서 내 검색 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DocWebView(html: File, handle: WebViewHandle, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true // 시트 탭 전환·슬라이드 맞춤용 (앱이 생성한 스크립트만 포함)
                @Suppress("DEPRECATION")
                settings.allowFileAccess = true
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                settings.setSupportZoom(true)
                settings.useWideViewPort = true // viewport 메타 태그의 확대 범위(0.25~8배)를 적용 → 두 손가락 확대/축소
                settings.blockNetworkLoads = true
                webViewClient = object : WebViewClient() {
                    // 외부 링크 이동 차단 (완전 오프라인)
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = !request.url.toString().startsWith("file://")
                }
                setFindListener { active, total, done -> if (done) handle.onFindResult?.invoke(if (total == 0) 0 else active + 1, total) }
                loadUrl("file://" + html.absolutePath)
                handle.webView = this
            }
        },
        onRelease = { it.destroy(); handle.webView = null },
    )
}

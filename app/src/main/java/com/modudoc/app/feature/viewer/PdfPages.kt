package com.modudoc.app.feature.viewer

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File

/**
 * 안드로이드 내장 PdfRenderer 래퍼. PdfRenderer 는 동시에 한 페이지만 열 수 있으므로 Mutex 로 직렬화하고,
 * 렌더링한 비트맵은 메모리 한도 내 LRU 캐시에 보관한다.
 */
class PdfPages(file: File) : Closeable {
    private val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = try { PdfRenderer(pfd) } catch (e: Exception) { pfd.close(); throw e }
    private val mutex = Mutex()
    val count: Int = renderer.pageCount

    /** 각 페이지 크기(포인트 단위, 회전 반영) */
    val sizes: List<Pair<Int, Int>> = (0 until count).map { i ->
        renderer.openPage(i).use { it.width to it.height }
    }

    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 5).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun cached(index: Int, widthPx: Int): Bitmap? = cache.get("$index@$widthPx")

    suspend fun render(index: Int, widthPx: Int): Bitmap {
        cached(index, widthPx)?.let { return it }
        return mutex.withLock {
            withContext(Dispatchers.IO) {
                cache.get("$index@$widthPx") ?: renderer.openPage(index).use { page ->
                    val w = widthPx.coerceIn(50, 4000)
                    val h = (w.toLong() * page.height / page.width.coerceAtLeast(1)).toInt().coerceIn(50, 6000)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    cache.put("$index@$widthPx", bmp)
                    bmp
                }
            }
        }
    }

    /** 저장/변환용 고해상도 렌더링 (캐시하지 않음) */
    suspend fun renderForExport(index: Int, dpi: Int, maxSide: Int = 6000): Bitmap = mutex.withLock {
        withContext(Dispatchers.IO) {
            renderer.openPage(index).use { page ->
                var w = page.width * dpi / 72
                var h = page.height * dpi / 72
                val scale = minOf(1.0, maxSide.toDouble() / maxOf(w, h))
                w = (w * scale).toInt().coerceAtLeast(1); h = (h * scale).toInt().coerceAtLeast(1)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                bmp
            }
        }
    }

    /** 문서 내 검색 (Android 15 이상에서만 PdfRenderer 텍스트 검색 지원) — 일치하는 페이지 목록 */
    suspend fun search(query: String): List<Int>? {
        if (Build.VERSION.SDK_INT < 35) return null
        return mutex.withLock {
            withContext(Dispatchers.IO) {
                (0 until count).filter { i -> renderer.openPage(i).use { it.searchText(query).isNotEmpty() } }
            }
        }
    }

    override fun close() {
        runCatching { renderer.close() }
        runCatching { pfd.close() }
        cache.evictAll()
    }

    companion object {
        fun isPasswordProtected(file: File): Boolean = try {
            PdfPages(file).close(); false
        } catch (e: SecurityException) { true }
    }
}

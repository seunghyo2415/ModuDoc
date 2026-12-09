package com.modudoc.app.feature.imagepdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * 여러 이미지 → 하나의 PDF. PdfBox-Android 로 JPEG 압축해 넣으므로 PdfDocument 방식보다 파일이 훨씬 작다.
 */
object ImagePdfMaker {
    enum class PageSize(val label: String, val w: Float, val h: Float) {
        A4("A4", 595.28f, 841.89f), LETTER("레터", 612f, 792f), B5("B5", 498.9f, 708.66f), FIT("이미지 크기", 0f, 0f)
    }
    enum class Orientation(val label: String) { AUTO("자동"), PORTRAIT("세로"), LANDSCAPE("가로") }
    enum class Margin(val label: String, val pt: Float) { NONE("없음", 0f), SMALL("좁게", 18f), NORMAL("보통", 36f) }

    data class Options(
        val pageSize: PageSize = PageSize.A4,
        val orientation: Orientation = Orientation.AUTO,
        val margin: Margin = Margin.SMALL,
        val quality: Float = 0.85f,
        val maxPx: Int = 2480,
    )

    /** 메모리 절약을 위해 축소 디코딩 + EXIF 회전 반영. Bitmap 은 픽셀을 읽을 수 있는 소프트웨어 비트맵 */
    fun decode(context: Context, uri: Uri, maxPx: Int): Bitmap {
        if (Build.VERSION.SDK_INT >= 28) {
            val src = ImageDecoder.createSource(context.contentResolver, uri)
            return ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val longest = maxOf(info.size.width, info.size.height)
                if (longest > maxPx) {
                    val s = maxPx.toFloat() / longest
                    decoder.setTargetSize((info.size.width * s).toInt().coerceAtLeast(1), (info.size.height * s).toInt().coerceAtLeast(1))
                }
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
        val bmp = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: error("이미지를 읽을 수 없습니다 (지원하지 않는 형식일 수 있음)")
        val rotation = context.contentResolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
        return if (rotation == 0) bmp else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
    }

    suspend fun make(context: Context, uris: List<Uri>, out: File, opt: Options, progress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { doc ->
            uris.forEachIndexed { i, uri ->
                coroutineContext.ensureActive()
                val bmp = decode(context, uri, opt.maxPx)
                addImagePage(doc, bmp, opt)
                bmp.recycle()
                progress((i + 1f) / uris.size)
            }
            doc.save(out)
        }
    }

    fun addImagePage(doc: PDDocument, bmp: Bitmap, opt: Options) {
        val landscapeImg = bmp.width > bmp.height
        val (pw, ph) = if (opt.pageSize == PageSize.FIT) {
            bmp.width * 72f / 150f + opt.margin.pt * 2 to bmp.height * 72f / 150f + opt.margin.pt * 2
        } else {
            val land = when (opt.orientation) { Orientation.AUTO -> landscapeImg; Orientation.PORTRAIT -> false; Orientation.LANDSCAPE -> true }
            if (land) opt.pageSize.h to opt.pageSize.w else opt.pageSize.w to opt.pageSize.h
        }
        val page = PDPage(PDRectangle(pw, ph))
        doc.addPage(page)
        val img = if (bmp.hasAlpha()) LosslessFactory.createFromImage(doc, bmp) else JPEGFactory.createFromImage(doc, bmp, opt.quality)
        val aw = pw - opt.margin.pt * 2; val ah = ph - opt.margin.pt * 2
        val s = minOf(aw / bmp.width, ah / bmp.height)
        val dw = bmp.width * s; val dh = bmp.height * s
        PDPageContentStream(doc, page).use { cs -> cs.drawImage(img, (pw - dw) / 2, (ph - dh) / 2, dw, dh) }
    }
}

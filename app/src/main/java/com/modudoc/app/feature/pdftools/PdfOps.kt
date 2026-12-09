package com.modudoc.app.feature.pdftools

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * PdfBox-Android 기반 PDF 편집 도구. 큰 파일도 처리할 수 있도록 임시 파일 기반 메모리 설정을 사용한다.
 */
object PdfOps {
    private fun mem() = MemoryUsageSetting.setupTempFileOnly()

    fun load(file: File, password: String? = null): PDDocument = PDDocument.load(file, password ?: "", mem())

    /** 여러 PDF 를 순서대로 하나로 */
    suspend fun merge(files: List<File>, out: File) = withContext(Dispatchers.IO) {
        val m = PDFMergerUtility()
        files.forEach { m.addSource(it) }
        m.destinationFileName = out.absolutePath
        m.mergeDocuments(mem())
    }

    /** 범위별로 나누기. ranges: 각 결과 파일에 들어갈 0 기반 페이지 목록 */
    suspend fun split(file: File, ranges: List<List<Int>>, outDir: File, base: String, progress: (Float) -> Unit): List<File> = withContext(Dispatchers.IO) {
        val results = ArrayList<File>()
        load(file).use { src ->
            ranges.forEachIndexed { k, pages ->
                coroutineContext.ensureActive()
                PDDocument(mem()).use { dst ->
                    pages.forEach { i -> dst.importPage(src.getPage(i)) }
                    val name = if (pages.size == 1) "${base}_p${pages[0] + 1}.pdf" else "${base}_p${pages.first() + 1}-${pages.last() + 1}.pdf"
                    val f = File(outDir, name)
                    dst.save(f)
                    results.add(f)
                }
                progress((k + 1f) / ranges.size)
            }
        }
        results
    }

    data class PageEdit(val index: Int, val rotate: Int)

    /** 페이지 정리: 목록 순서대로 재배치, 목록에 없는 페이지는 삭제, rotate 만큼 추가 회전 */
    suspend fun organize(file: File, edits: List<PageEdit>, out: File) = withContext(Dispatchers.IO) {
        load(file).use { doc ->
            val pages = (0 until doc.numberOfPages).map { doc.getPage(it) }
            pages.forEach { doc.pages.remove(it) }
            for (e in edits) {
                val p = pages[e.index]
                if (e.rotate != 0) p.rotation = ((p.rotation + e.rotate) % 360 + 360) % 360
                doc.pages.add(p)
            }
            doc.save(out)
        }
    }

    enum class CompressLevel(val label: String, val quality: Float, val maxPx: Int) {
        STRONG("강하게 (화질 낮음)", 0.5f, 1200), NORMAL("보통", 0.7f, 1700), LIGHT("약하게 (화질 유지)", 0.85f, 2400)
    }

    /** 용량 줄이기: 페이지 안의 큰 이미지를 다시 JPEG 압축·축소. 반환: 처리한 이미지 수 */
    suspend fun compress(file: File, out: File, level: CompressLevel, progress: (Float) -> Unit): Int = withContext(Dispatchers.IO) {
        var count = 0
        load(file).use { doc ->
            val n = doc.numberOfPages
            val done = HashMap<Any, PDImageXObject>()
            for (pi in 0 until n) {
                coroutineContext.ensureActive()
                val res = doc.getPage(pi).resources ?: continue
                for (name in res.xObjectNames.toList()) {
                    val img = runCatching { res.getXObject(name) }.getOrNull() as? PDImageXObject ?: continue
                    done[img.cosObject]?.let { res.put(name, it); continue }
                    if (img.width * img.height < 300 * 300) continue
                    if (img.cosObject.containsKey(com.tom_roush.pdfbox.cos.COSName.SMASK) || img.isStencil) continue
                    val bmp = runCatching { img.image }.getOrNull() ?: continue
                    if (bmp.hasAlpha()) { bmp.recycle(); continue }
                    val s = minOf(1f, level.maxPx.toFloat() / maxOf(bmp.width, bmp.height))
                    val scaled = if (s < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt().coerceAtLeast(1), (bmp.height * s).toInt().coerceAtLeast(1), true) else bmp
                    val replacement = JPEGFactory.createFromImage(doc, scaled, level.quality)
                    res.put(name, replacement)
                    done[img.cosObject] = replacement
                    if (scaled !== bmp) scaled.recycle()
                    bmp.recycle()
                    count++
                }
                progress((pi + 1f) / n)
            }
            doc.save(out)
        }
        count
    }

    /** 암호 설정 (AES-256). 열람 암호와 권한(소유자) 암호 */
    suspend fun encrypt(file: File, out: File, userPassword: String, ownerPassword: String?) = withContext(Dispatchers.IO) {
        load(file).use { doc ->
            val policy = StandardProtectionPolicy(ownerPassword?.ifEmpty { null } ?: userPassword, userPassword, AccessPermission())
            policy.encryptionKeyLength = 256
            doc.protect(policy)
            doc.save(out)
        }
    }

    /** 암호 해제 (사용자가 암호를 아는 경우) */
    suspend fun decrypt(file: File, out: File, password: String) = withContext(Dispatchers.IO) {
        load(file, password).use { doc ->
            doc.isAllSecurityToBeRemoved = true
            doc.save(out)
        }
    }

    /** 표시 방향(회전 반영) 기준 페이지 크기 */
    fun displaySize(page: PDPage): Pair<Float, Float> {
        val box = page.cropBox
        return if (page.rotation % 180 != 0) box.height to box.width else box.width to box.height
    }

    /**
     * 화면에 보이는 방향 그대로 그린 투명 비트맵을 페이지 전체에 덧씌운다 (주석·서명·워터마크 공통).
     * 페이지 회전(0/90/180/270)을 고려해 변환 행렬을 계산한다.
     */
    fun overlayBitmap(doc: PDDocument, page: PDPage, bitmap: Bitmap, alpha: Float = 1f) {
        val img = LosslessFactory.createFromImage(doc, bitmap)
        val box = page.cropBox
        val x0 = box.lowerLeftX; val y0 = box.lowerLeftY; val w = box.width; val h = box.height
        val m = when ((page.rotation % 360 + 360) % 360) {
            90 -> Matrix(0f, h, -w, 0f, x0 + w, y0)
            180 -> Matrix(-w, 0f, 0f, -h, x0 + w, y0 + h)
            270 -> Matrix(0f, -h, w, 0f, x0, y0 + h)
            else -> Matrix(w, 0f, 0f, h, x0, y0)
        }
        PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
            if (alpha < 1f) cs.setGraphicsStateParameters(PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = alpha })
            cs.drawImage(img, m)
        }
    }

    /** 워터마크: 한글 글꼴 문제를 피하려고 안드로이드 글꼴로 비트맵을 그려 덧씌운다 */
    suspend fun watermark(file: File, out: File, text: String, opacity: Float, diagonal: Boolean, progress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        load(file).use { doc ->
            val n = doc.numberOfPages
            for (i in 0 until n) {
                coroutineContext.ensureActive()
                val page = doc.getPage(i)
                val (pw, ph) = displaySize(page)
                val bw = 1200; val bh = (bw * ph / pw).toInt().coerceAtLeast(1)
                val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                val c = Canvas(bmp)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(255, 120, 120, 120); typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER
                }
                // 대각선 길이에 맞춰 글자 크기 결정
                val diag = if (diagonal) kotlin.math.hypot(bw.toDouble(), bh.toDouble()).toFloat() else bw.toFloat()
                paint.textSize = 100f
                val tw = paint.measureText(text).coerceAtLeast(1f)
                paint.textSize = (100f * diag * 0.7f / tw).coerceAtMost(bh * 0.4f)
                c.save()
                c.translate(bw / 2f, bh / 2f)
                if (diagonal) c.rotate(-Math.toDegrees(kotlin.math.atan2(bh.toDouble(), bw.toDouble())).toFloat())
                c.drawText(text, 0f, paint.textSize / 3, paint)
                c.restore()
                overlayBitmap(doc, page, bmp, opacity)
                bmp.recycle()
                progress((i + 1f) / n)
            }
            doc.save(out)
        }
    }
}

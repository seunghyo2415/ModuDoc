package com.modudoc.app.feature.annotate

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import java.io.File

/** 주석 — 좌표는 페이지(표시 방향) 기준 0~1 정규화 값 */
sealed interface Annot {
    data class Stroke(val points: List<Pair<Float, Float>>, val color: Int, val width: Float, val highlighter: Boolean) : Annot
    data class Note(val x: Float, val y: Float, val text: String, val size: Float, val color: Int) : Annot
    data class Signature(val file: String, val x: Float, val y: Float, val w: Float, val aspect: Float) : Annot
}

object AnnotRenderer {
    private val sigCache = HashMap<String, Bitmap?>()
    fun sigBitmap(path: String): Bitmap? = sigCache.getOrPut(path) { BitmapFactory.decodeFile(path) }

    /** 안드로이드 Canvas 에 주석 그리기 — 화면 미리보기와 PDF 저장 모두 같은 코드 사용 */
    fun draw(canvas: Canvas, list: List<Annot>, w: Float, h: Float) {
        for (a in list) when (a) {
            is Annot.Stroke -> {
                if (a.points.isEmpty()) continue
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
                    color = a.color; strokeWidth = a.width * w
                    if (a.highlighter) { alpha = 90; strokeCap = Paint.Cap.SQUARE }
                }
                val path = Path()
                a.points.forEachIndexed { i, (x, y) -> if (i == 0) path.moveTo(x * w, y * h) else path.lineTo(x * w, y * h) }
                if (a.points.size == 1) path.lineTo(a.points[0].first * w + 0.5f, a.points[0].second * h)
                canvas.drawPath(path, p)
            }
            is Annot.Note -> {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = a.color; textSize = a.size * w; typeface = Typeface.DEFAULT }
                var y = a.y * h
                for (line in a.text.split('\n')) { canvas.drawText(line, a.x * w, y, p); y += p.textSize * 1.25f }
            }
            is Annot.Signature -> {
                val bmp = sigBitmap(a.file) ?: continue
                val dw = a.w * w; val dh = dw / a.aspect
                canvas.drawBitmap(bmp, null, RectF(a.x * w, a.y * h, a.x * w + dw, a.y * h + dh), Paint(Paint.FILTER_BITMAP_FLAG))
            }
        }
    }
}

/** 손글씨 서명 저장소 — 앱 내부 저장소(기기에만 보관) */
object SignatureStore {
    private fun dir(ctx: Context) = File(ctx.filesDir, "signatures").apply { mkdirs() }
    fun list(ctx: Context): List<File> = dir(ctx).listFiles { f -> f.extension == "png" }?.sortedByDescending { it.lastModified() } ?: emptyList()
    fun delete(f: File) { f.delete() }

    /** 서명 획을 투명 배경 PNG 로 저장 (여백을 잘라냄) */
    fun save(ctx: Context, strokes: List<List<Pair<Float, Float>>>, color: Int): File? {
        val pts = strokes.flatten()
        if (pts.isEmpty()) return null
        val pad = 12f; val stroke = 7f
        val minX = pts.minOf { it.first } - pad; val minY = pts.minOf { it.second } - pad
        val maxX = pts.maxOf { it.first } + pad; val maxY = pts.maxOf { it.second } + pad
        val bmp = Bitmap.createBitmap((maxX - minX).toInt().coerceAtLeast(10), (maxY - minY).toInt().coerceAtLeast(10), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; this.color = color }
        for (s in strokes) {
            val path = Path()
            s.forEachIndexed { i, (x, y) -> if (i == 0) path.moveTo(x - minX, y - minY) else path.lineTo(x - minX, y - minY) }
            c.drawPath(path, p)
        }
        val f = File(dir(ctx), "sig_${System.currentTimeMillis()}.png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return f
    }
}

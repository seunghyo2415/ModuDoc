package com.modudoc.app.qa

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.modudoc.app.feature.label.LabelPhotoViewModel
import com.modudoc.app.feature.ocr.awaitResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * 글자 인식 자체 점검 (qa 빌드 전용). 실제 사진 대신 앱이 직접 그린 "모니터 화면 비슷한 이미지"를 사용.
 * 결과는 logcat 태그 MODUDOC_SELFTEST 로 출력.
 */
class OcrSelfTestActivity : androidx.activity.ComponentActivity() {
    private fun log(s: String) = Log.i("MODUDOC_SELFTEST", s)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CoroutineScope(Dispatchers.Main).launch {
            var ok = true
            val shots = ArrayList<Triple<String, Bitmap, Pair<List<com.modudoc.core.label.VotedChar>?, List<android.graphics.RectF>?>>>()
            for ((name, bmp, expect) in listOf(
                Triple("light", screen(false), "KM8RMESA6VU186329"), Triple("dark", screen(true), "KM8RLES27VU167333"),
                Triple("tilted", skew(screen(false), side = false), "KM8RMESA6VU186329"),
                Triple("side", skew(screen(false), side = true), "KM8RMESA6VU186329"),
            )) {
                try {
                    val k = TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build()).process(InputImage.fromBitmap(bmp, 0)).awaitResult()
                    log("$name KOREAN: " + k.text.replace('\n', '|'))
                    val f = File(cacheDir, "selftest_$name.png").apply { outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                    val vm = LabelPhotoViewModel(application)
                    vm.recognizePhoto(Uri.fromFile(f))
                    var waited = 0
                    while (vm.chars.value == null && vm.message.value == null && waited < 120_000) { delay(500); waited += 500 }
                    delay(500)
                    val code = vm.code.value
                    vm.lastReads.forEach { log("$name READ $it") }
                    vm.chars.value?.forEachIndexed { i, c -> if (c.needsCheck) log("$name FLAG #${i + 1} '${c.ch}' votes=${c.votes}/${c.total} minConf=${c.minConf} alts=${c.alternatives}") }
                    if (code != expect) ok = false
                    // 화면 확인용: 확대 사진 + 바로 아래 글자 줄을 실제 앱 부품으로 그려 둠 (CI 가 화면을 캡처)
                    val c = vm.cropPreview.value; val ch = vm.chars.value; val ce = vm.charBoxes.value
                    log("$name BOXES ${ce?.size} ${ce?.joinToString(",") { "%.2f-%.2f".format(it.left, it.right) }}")
                    if (c != null) shots += Triple(name, c, ch to ce)
                    log("$name PIPELINE code=$code expect=$expect match=${code == expect} unchecked=${vm.uncheckedCount()} reads=${vm.readCount.value} message=${vm.message.value}")
                    if (vm.message.value?.contains("못했습니다") == true || vm.message.value?.contains("실패") == true) ok = false
                } catch (e: Throwable) {
                    ok = false
                    log("$name ERROR ${e.javaClass.name}: ${e.message}")
                    Log.e("MODUDOC_SELFTEST", "trace", e)
                }
            }
            setContent {
                androidx.compose.material3.MaterialTheme {
                    androidx.compose.foundation.layout.Column(
                        androidx.compose.ui.Modifier.padding(12.dp),
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
                    ) {
                        shots.forEach { (n, bmp2, cc) ->
                            androidx.compose.material3.Text(n)
                            com.modudoc.app.feature.label.CompareStrip(bmp2, cc.first, "", cc.second, emptySet()) {}
                        }
                    }
                }
            }
            log(if (ok) "RESULT PASS" else "RESULT FAIL")
        }
    }

    /** 기울어짐(약 12°) 또는 측면 촬영(한쪽이 작아 보이는 사다리꼴 원근) 흉내 */
    private fun skew(src: Bitmap, side: Boolean): Bitmap {
        val w = src.width.toFloat(); val h = src.height.toFloat()
        val out = Bitmap.createBitmap(src.width + 400, src.height + 400, Bitmap.Config.ARGB_8888)
        val c = Canvas(out); c.drawColor(Color.rgb(25, 25, 25))
        val m = android.graphics.Matrix()
        val dst = if (side) floatArrayOf(200f, 200f, 200f + w * 0.8f, 330f, 200f + w * 0.8f, 200f + h - 130f, 200f, 200f + h)
        else floatArrayOf(260f, 200f, 260f + w * 0.98f, 200f + w * 0.21f, 260f + w * 0.98f - h * 0.21f, 200f + w * 0.21f + h * 0.98f, 260f - h * 0.21f, 200f + h * 0.98f)
        m.setPolyToPoly(floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h), 0, dst, 0, 4)
        c.drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /** 모니터 프로그램 화면 비슷한 이미지: 표 + 크게 표시된 코드, 약한 줄무늬(모아레 흉내) */
    private fun screen(dark: Boolean): Bitmap {
        val w = 1600; val h = 1000
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(if (dark) Color.rgb(30, 34, 40) else Color.rgb(235, 238, 240))
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.SANS_SERIF; color = if (dark) Color.rgb(210, 220, 220) else Color.rgb(40, 40, 60) }
        p.textSize = 30f
        c.drawText("SEQ NO.      VIN NO.                    Car-type", 60f, 90f, p)
        listOf("0031  KM8RLESA9VU186327  LX3H", "0032  KM8RH5SA9VU186328  LX3H", "0033  KM8RLES27VU167333  LX3").forEachIndexed { i, t -> c.drawText(t, 60f, 150f + i * 50, p) }
        val band = Paint().apply { color = if (dark) Color.rgb(20, 60, 70) else Color.rgb(64, 200, 200) }
        c.drawRect(0f, 420f, w.toFloat(), 560f, band)
        p.textSize = 110f
        p.color = if (dark) Color.rgb(230, 240, 240) else Color.rgb(20, 40, 110)
        c.drawText(if (dark) "KM8RLES27VU167333" else "KM8RMESA6VU186329", 80f, 530f, p)
        p.textSize = 30f
        c.drawText("Date 2026-12-10 11:45:11  LX3H", 60f, 700f, p)
        // 약한 줄무늬
        val stripe = Paint().apply { color = Color.argb(28, 0, 0, 0); strokeWidth = 2f }
        var y = 0f
        while (y < h) { c.drawLine(0f, y, w.toFloat(), y + 40f, stripe); y += 7f }
        return b
    }
}

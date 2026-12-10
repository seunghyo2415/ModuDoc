package com.modudoc.app.feature.label

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.modudoc.core.label.Consensus
import com.modudoc.core.label.ReadChar
import com.modudoc.core.label.VotedChar
import com.modudoc.app.data.FileAccess
import com.modudoc.app.feature.imagepdf.ImagePdfMaker
import com.modudoc.app.feature.ocr.awaitResult
import com.modudoc.app.ui.components.Busy
import com.modudoc.core.label.LabelName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

/** 인식된 한 줄: 화면에 상자로 표시하고, 누르면 이 줄의 글자가 선택된다 */
data class OcrLine(val text: String, val box: RectF, val score: Int, val quad: FloatArray? = null) {
    override fun equals(other: Any?) = other is OcrLine && other.text == text && other.box == box
    override fun hashCode() = text.hashCode() * 31 + box.hashCode()
}

/** 저장 완료 기록 */
data class SavedItem(val name: String, val movedOriginal: Boolean)

/**
 * 각인 사진 정리
 * ① 제품 사진 촬영(또는 선택) → ② 각인 글자 사진 촬영 후 원하는 줄을 탭/영역 선택해 인식
 * → ③ "각인문자. [yy.MM.dd].jpg" 이름으로 USB(또는 고른 폴더)에 저장하고 휴대폰 쪽 사본은 지움(잘라내기).
 * 모든 인식은 휴대폰 안에서(ML Kit, 오프라인) 처리.
 */
class LabelPhotoViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx: Context get() = getApplication()
    private val prefs = app.getSharedPreferences("label_photo", Context.MODE_PRIVATE)
    private val workDir = File(app.cacheDir, "label").apply { mkdirs() }
    private val recognizer by lazy { TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build()) }

    /** 저장할 제품 사진: 앱이 찍은 임시 파일 또는 사용자가 고른 사진 Uri */
    val productFile = MutableStateFlow<File?>(prefs.getString("product", null)?.let(::File)?.takeIf { it.exists() })
    val productPicked = MutableStateFlow<Uri?>(prefs.getString("picked", null)?.let(Uri::parse))
    val ocrBitmap = MutableStateFlow<Bitmap?>(null)
    val lines = MutableStateFlow<List<OcrLine>>(emptyList())
    val selectedBox = MutableStateFlow<RectF?>(null)
    val code = MutableStateFlow(prefs.getString("code", "") ?: "")
    val onlyAlnum = MutableStateFlow(prefs.getBoolean("onlyAlnum", true))
    /** 여러 번 읽은 결과의 글자별 투표 (null = 사람이 직접 입력) */
    val chars = MutableStateFlow<List<VotedChar>?>(null)
    val confirmed = MutableStateFlow<Set<Int>>(emptySet())
    val readCount = MutableStateFlow(0)
    val cropPreview = MutableStateFlow<Bitmap?>(null)
    /** 확대 사진 속 각 글자의 가로 위치(0~1). 사진 바로 밑에 같은 위치로 글자를 늘어놓아 한눈에 비교하기 위함 */
    /** 확대 사진 속 글자별 위치 (0~1 비율, 왼·위·오른·아래). 사진 밑 비교 줄에 같은 자리·같은 크기로 그리는 데 사용 */
    val charBoxes = MutableStateFlow<List<RectF>?>(null)
    /** 점검용: 마지막으로 여러 번 읽은 결과 (방법별 글자·확신도) */
    @Volatile var lastReads: List<String> = emptyList()
    val template = MutableStateFlow(prefs.getString("template", LabelName.DEFAULT_TEMPLATE) ?: LabelName.DEFAULT_TEMPLATE)
    val datePattern = MutableStateFlow(prefs.getString("datePattern", LabelName.DEFAULT_DATE_PATTERN) ?: LabelName.DEFAULT_DATE_PATTERN)
    val folder = MutableStateFlow(prefs.getString("folder", null)?.let(Uri::parse))
    val busy = MutableStateFlow<Busy?>(null)
    val message = MutableStateFlow<String?>(null)
    val saved = MutableStateFlow<List<SavedItem>>(emptyList())
    val date: LocalDate get() = LocalDate.now()

    init {
        // 앱이 카메라를 띄운 사이 종료됐다가 돌아온 경우: 마지막 글자 사진을 다시 읽음
        prefs.getString("ocrShot", null)?.let(::File)?.takeIf { it.exists() }?.let {
            // 확인 표시는 저장되지 않으므로, 오타 방지를 위해 다시 읽어 확인부터 다시 한다
            code.value = ""
            recognizePhoto(Uri.fromFile(it))
        }
    }

    fun hasProduct() = productFile.value != null || productPicked.value != null

    // ---------------- ① 제품 사진 ----------------

    /** 카메라 앱에 넘길 임시 파일 (FileProvider Uri). 갤러리에 남지 않도록 앱 캐시에 저장 */
    fun newCaptureTarget(kind: String): Pair<File, Uri> {
        val f = File(workDir, "${kind}_${System.currentTimeMillis()}.jpg")
        prefs.edit().putString("pending_$kind", f.absolutePath).apply()
        return f to androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    }

    fun pendingCapture(kind: String): File? = prefs.getString("pending_$kind", null)?.let(::File)

    fun onProductCaptured(ok: Boolean) {
        val f = pendingCapture("product")
        prefs.edit().remove("pending_product").apply()
        if (!ok || f == null || !f.exists() || f.length() == 0L) { f?.delete(); return }
        clearProduct()
        productFile.value = f
        prefs.edit().putString("product", f.absolutePath).apply()
    }

    fun onProductPicked(uri: Uri) {
        clearProduct()
        runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        productPicked.value = uri
        prefs.edit().putString("picked", uri.toString()).apply()
    }

    private fun clearProduct() {
        productFile.value?.delete()
        productFile.value = null
        productPicked.value = null
        prefs.edit().remove("product").remove("picked").apply()
    }

    fun productUri(): Uri? = productFile.value?.let(Uri::fromFile) ?: productPicked.value

    // ---------------- ② 글자 인식 ----------------

    fun onOcrCaptured(ok: Boolean) {
        val f = pendingCapture("ocr")
        prefs.edit().remove("pending_ocr").apply()
        if (!ok || f == null || !f.exists() || f.length() == 0L) { f?.delete(); return }
        prefs.getString("ocrShot", null)?.let { File(it).takeIf { o -> o != f }?.delete() }
        prefs.edit().putString("ocrShot", f.absolutePath).apply()
        recognizePhoto(Uri.fromFile(f))
    }

    /** 제품 사진에서 바로 인식 (글자가 잘 보이게 찍었을 때) */
    fun recognizeProduct() { productUri()?.let { recognizePhoto(it) } }

    fun recognizePhoto(uri: Uri, restoring: Boolean = false) = viewModelScope.launch {
        busy.value = Busy("글자를 찾는 중…")
        try {
            val bmp = withContext(Dispatchers.IO) { ImagePdfMaker.decode(ctx, uri, 4000) }
            ocrBitmap.value = bmp
            selectedBox.value = null
            chars.value = null
            cropPreview.value = null
            var (useBmp, found) = detectLines(bmp)
            // 글자를 거의 못 찾았으면 사진을 90°/270°/180° 돌려서 다시 찾아 봄 (세워 찍기·거꾸로 찍기 보정)
            if ((found.maxOfOrNull { it.score } ?: 0) < 12) {
                for (deg in listOf(90f, 270f, 180f)) {
                    val rot = withContext(Dispatchers.Default) { Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, android.graphics.Matrix().apply { postRotate(deg) }, true) }
                    val (b2, f2) = detectLines(rot)
                    if ((f2.maxOfOrNull { it.score } ?: 0) > (found.maxOfOrNull { it.score } ?: 0)) { useBmp = b2; found = f2 }
                    if ((found.maxOfOrNull { it.score } ?: 0) >= 12) break
                }
                if (useBmp !== bmp) ocrBitmap.value = useBmp
            }
            lines.value = found
            if (found.isEmpty()) message.value = "글자를 찾지 못했습니다. 글자 부분을 손가락으로 드래그해 영역을 지정하거나, 더 가까이·밝게 다시 찍어 보세요."
            else if (!restoring) {
                // 영문+숫자가 섞인 가장 그럴듯한 줄을 자동 선택 (다른 후보와 점수 차가 있을 때만)
                val sorted = found.sortedByDescending { it.score }
                val best = sorted.first()
                if (best.score >= 12 && (sorted.size == 1 || best.score > sorted[1].score)) selectLine(best)
            }
        } catch (e: Throwable) {
            message.value = "사진을 읽지 못했습니다: ${e.message}"
        } finally { busy.value = null }
    }

    /** 사진 전체에서 글자 줄 찾기. 각 줄의 네 모서리(기울기·원근 포함)도 함께 기억 */
    private suspend fun detectLines(bmp: Bitmap): Pair<Bitmap, List<OcrLine>> {
        val result = recognizer.process(InputImage.fromBitmap(bmp, 0)).awaitResult()
        val found = result.textBlocks.flatMap { it.lines }.mapNotNull { l ->
            val b = l.boundingBox ?: return@mapNotNull null
            OcrLine(l.text, RectF(b), LabelName.score(LabelName.codePart(l.text)), lineQuad(l))
        }
        return bmp to found
    }

    /**
     * 줄의 네 모서리 [TL, TR, BR, BL]. 첫 단어의 왼쪽 변과 마지막 단어의 오른쪽 변을 쓰므로
     * 옆에서 찍어 한쪽이 작게 보이는(사다리꼴) 경우와 기울어진 경우를 모두 담는다.
     */
    private fun lineQuad(l: Text.Line): FloatArray? {
        val els = l.elements.filter { it.cornerPoints?.size == 4 }
        if (els.isEmpty()) return l.cornerPoints?.takeIf { it.size == 4 }?.let { p -> floatArrayOf(p[0].x.toFloat(), p[0].y.toFloat(), p[1].x.toFloat(), p[1].y.toFloat(), p[2].x.toFloat(), p[2].y.toFloat(), p[3].x.toFloat(), p[3].y.toFloat()) }
        // 줄 방향(왼→오) 기준으로 첫/마지막 단어
        val lp = l.cornerPoints
        val dx = if (lp != null && lp.size == 4) (lp[1].x - lp[0].x).toFloat() else 1f
        val dy = if (lp != null && lp.size == 4) (lp[1].y - lp[0].y).toFloat() else 0f
        fun along(e: Text.Element) = e.cornerPoints!!.let { (it[0].x + it[3].x) * dx + (it[0].y + it[3].y) * dy }
        val first = els.minBy { along(it) }.cornerPoints!!
        val last = els.maxBy { along(it) }.cornerPoints!!
        return floatArrayOf(
            first[0].x.toFloat(), first[0].y.toFloat(), last[1].x.toFloat(), last[1].y.toFloat(),
            last[2].x.toFloat(), last[2].y.toFloat(), first[3].x.toFloat(), first[3].y.toFloat(),
        )
    }

    /** 줄 탭: 그 줄을 반듯하게 펴서 여러 방법으로 다시 읽어 확인 */
    fun selectLine(line: OcrLine) { verify(line.box, singleLine = true, quad = line.quad) }

    /** 드래그한 영역(비트맵 좌표)만 여러 방법으로 다시 읽어 확인. 영역 안 줄들의 기울기로 반듯하게 폄 */
    fun recognizeRegion(rect: RectF) {
        val inside = lines.value.filter { rect.contains(it.box.centerX(), it.box.centerY()) && it.quad != null }.sortedBy { it.box.centerY() }
        val quad = if (inside.isEmpty()) null else {
            val top = inside.first().quad!!; val bot = inside.last().quad!!
            floatArrayOf(top[0], top[1], top[2], top[3], bot[4], bot[5], bot[6], bot[7])
        }
        verify(rect, singleLine = false, quad = quad)
    }

    /**
     * 오타 방지 핵심: 선택한 부분을 잘라
     *  - 기울기·원근을 펴고, 확대 배율 3가지 + 물결무늬 제거 흐림 2가지 + 대비 강화 + 색 반전 = 7가지 이미지로 만들어
     *  - 각각 읽은 뒤(총 7번)
     *  - 글자별로 투표한다. 한 번이라도 다르게 읽힌 글자, 확신도가 낮은 글자는 "확인 필요"로 표시.
     */
    private fun verify(box: RectF, singleLine: Boolean, quad: FloatArray? = null) = viewModelScope.launch {
        val src = ocrBitmap.value ?: return@launch
        val padY = box.height() * (if (singleLine) 0.35f else 0.08f)
        val padX = box.height() * (if (singleLine) 0.3f else 0.05f)
        val r = Rect(
            (box.left - padX).toInt().coerceIn(0, src.width - 1), (box.top - padY).toInt().coerceIn(0, src.height - 1),
            (box.right + padX).toInt().coerceIn(1, src.width), (box.bottom + padY).toInt().coerceIn(1, src.height),
        )
        if (r.width() < 8 || r.height() < 8) return@launch
        // 잘라낼 네 모서리: 줄 모서리(기울기·원근 보정) 또는 사각형
        val q = quad ?: floatArrayOf(box.left, box.top, box.right, box.top, box.right, box.bottom, box.left, box.bottom)
        val padYFrac = if (singleLine) 0.35f else 0.08f
        val padXFrac = if (singleLine) 0.3f else 0.05f
        selectedBox.value = RectF(box)
        busy.value = Busy("여러 번 읽어 확인하는 중…", 0f)
        try {
            val variants = listOf(
                // 모니터 화면 사진용: 확대 2종 + 물결무늬(모아레) 제거용 흐림 + 대비 강화 + 반전(어두운 화면/밝은 글자)
                Variant(60f, Look.NORMAL), Variant(100f, Look.NORMAL), Variant(140f, Look.NORMAL), Variant(80f, Look.SMOOTH),
                Variant(110f, Look.SMOOTH), Variant(80f, Look.CONTRAST), Variant(80f, Look.INVERT),
            )
            val models = listOf(recognizer) // 한글 모델이 영문·숫자도 같은 엔진으로 읽으므로 1개로 충분 (대신 이미지 변형을 늘림)
            val reads = ArrayList<List<ReadChar>>()
            val diag = ArrayList<String>()
            var step = 0
            var previewBoxes: List<RectF>? = null
            val lineH = if (singleLine || quad != null) quadHeight(q) else estimateLineHeight(box)
            val lineCount = if (singleLine) 1f else (quadHeight(q) / lineH.coerceAtLeast(1f)).coerceAtLeast(1f)
            for (v in variants) {
                val crop = withContext(Dispatchers.Default) { warpForOcr(src, q, padXFrac, padYFrac, v.height * lineCount, v) }
                if (v.height == 100f && v.look == Look.NORMAL) cropPreview.value = crop
                for (m in models) {
                    val t = m.process(InputImage.fromBitmap(crop, 0)).awaitResult()
                    val boxes = ArrayList<RectF>()
                    reads += toRead(t, crop.height / 2f, singleLine, boxes)
                    if (v.height == 100f && v.look == Look.NORMAL) previewBoxes = boxes.map {
                        RectF(it.left / crop.width, it.top / crop.height, it.right / crop.width, it.bottom / crop.height)
                    }
                    diag += "${v.look}/${v.height.toInt()}/${"kor"}: " + reads.last().joinToString("") { "${it.ch}" } + " min=" + (reads.last().minOfOrNull { it.conf } ?: -1f)
                    step++
                    busy.value = Busy("여러 번 읽어 확인하는 중… ($step/${variants.size * models.size})", step / (variants.size * models.size).toFloat())
                }
            }
            lastReads = diag
            val voted = Consensus.vote(reads)
            if (voted.isEmpty()) {
                message.value = "선택한 부분에서 글자를 찾지 못했습니다. 영역을 조금 넓게 잡거나 더 가까이·밝게 다시 찍어 보세요."
                return@launch
            }
            readCount.value = reads.count { it.isNotEmpty() }
            confirmed.value = emptySet()
            charBoxes.value = previewBoxes?.takeIf { b -> b.size == voted.size && b.all { it.left >= -0.01f && it.right <= 1.01f && it.width() > 0f && it.height() > 0f } }
            chars.value = voted
            setCode(Consensus.text(voted), fromRecognition = true)
        } catch (e: Throwable) {
            message.value = "인식 실패: ${e.message}"
        } finally { busy.value = null }
    }

    private fun estimateLineHeight(region: RectF): Float =
        lines.value.filter { RectF.intersects(it.box, region) }.map { it.box.height() }.maxOrNull() ?: region.height()

    /** 인식 결과 → 글자 목록. singleLine 이면 가운데에 가장 가까운 한 줄만 사용 */
    private fun toRead(t: Text, centerY: Float, singleLine: Boolean, boxes: MutableList<RectF>? = null): List<ReadChar> {
        val all = t.textBlocks.flatMap { it.lines }.filter { it.boundingBox != null }
        val chosen = if (singleLine) listOfNotNull(all.filter { LabelName.clean(it.text, onlyAlnum.value).isNotEmpty() }
            .minByOrNull { kotlin.math.abs(it.boundingBox!!.exactCenterY() - centerY) })
        else all.sortedWith(compareBy({ it.boundingBox!!.top / maxOf(1, it.boundingBox!!.height()) }, { it.boundingBox!!.left }))
        val out = ArrayList<ReadChar>()
        for (line in chosen) {
            val els = line.elements.sortedBy { it.boundingBox?.left ?: 0 }
            // 같은 줄의 "S/N:", "제조번호" 같은 항목 이름은 빼고 코드 부분만 (줄을 탭한 경우)
            val pick = if (singleLine) LabelName.codeTokens(els.map { it.text }) else els.indices.map { it to 0 }
            for ((idx, off) in pick) {
                val el = els[idx]
                // 글자별 확신도: 기호(symbol) 단위 정보가 있으면 사용
                val raw = ArrayList<Triple<Char, Float, RectF>>() // 글자, 확신도, 글자 칸(px)
                val syms = el.symbols
                if (syms.isNotEmpty()) syms.forEach { sy -> val b = sy.boundingBox?.let { RectF(it) } ?: RectF(-1f, -1f, -1f, -1f); sy.text.forEach { c -> raw += Triple(c, sy.confidence, b) } }
                else {
                    val b = el.boundingBox
                    el.text.forEachIndexed { i, c ->
                        raw += Triple(c, el.confidence, if (b == null) RectF(-1f, -1f, -1f, -1f) else RectF(
                            b.left + b.width() * i / el.text.length.toFloat(), b.top.toFloat(),
                            b.left + b.width() * (i + 1f) / el.text.length, b.bottom.toFloat()))
                    }
                }
                raw.drop(off).forEach { (c, conf, b) -> if (add(out, c, conf)) boxes?.add(b) }
            }
        }
        return out
    }

    private fun add(out: MutableList<ReadChar>, c: Char, conf: Float): Boolean {
        val u = c.uppercaseChar()
        if (!LabelName.keep(u, onlyAlnum.value)) return false
        out += ReadChar(u, if (conf > 0f) conf else -1f)
        return true
    }

    private enum class Look { NORMAL, SMOOTH, CONTRAST, INVERT }
    private data class Variant(val height: Float, val look: Look)

    private fun quadHeight(q: FloatArray): Float =
        maxOf(kotlin.math.hypot(q[6] - q[0], q[7] - q[1]), kotlin.math.hypot(q[4] - q[2], q[5] - q[3]))

    private fun quadWidth(q: FloatArray): Float =
        maxOf(kotlin.math.hypot(q[2] - q[0], q[3] - q[1]), kotlin.math.hypot(q[4] - q[6], q[5] - q[7]))

    /**
     * 네 모서리(q: TL,TR,BR,BL)로 둘러싼 부분을 반듯한 직사각형으로 펴서 잘라냄 (기울어짐·측면 촬영 원근 보정).
     * 전체 높이가 [targetH]px 정도가 되도록 확대하고, 흰 여백을 둠. 필요하면 흐림/대비 강화/반전.
     */
    private fun warpForOcr(src: Bitmap, q: FloatArray, padXFrac: Float, padYFrac: Float, targetH: Float, v: Variant): Bitmap {
        val tl = floatArrayOf(q[0], q[1]); val tr = floatArrayOf(q[2], q[3]); val br = floatArrayOf(q[4], q[5]); val bl = floatArrayOf(q[6], q[7])
        val hL = kotlin.math.hypot(bl[0] - tl[0], bl[1] - tl[1]).coerceAtLeast(1f)
        val hR = kotlin.math.hypot(br[0] - tr[0], br[1] - tr[1]).coerceAtLeast(1f)
        val ux0 = (tr[0] - tl[0]) + (br[0] - bl[0]); val uy0 = (tr[1] - tl[1]) + (br[1] - bl[1])
        val ul = kotlin.math.hypot(ux0, uy0).coerceAtLeast(1e-3f); val ux = ux0 / ul; val uy = uy0 / ul
        val h = maxOf(hL, hR); val w = quadWidth(q)
        val px = padXFrac * h
        // 여백만큼 바깥으로 넓힌 네 모서리
        val vLx = (bl[0] - tl[0]) / hL; val vLy = (bl[1] - tl[1]) / hL
        val vRx = (br[0] - tr[0]) / hR; val vRy = (br[1] - tr[1]) / hR
        val srcPts = floatArrayOf(
            tl[0] - vLx * padYFrac * hL - ux * px, tl[1] - vLy * padYFrac * hL - uy * px,
            tr[0] - vRx * padYFrac * hR + ux * px, tr[1] - vRy * padYFrac * hR + uy * px,
            br[0] + vRx * padYFrac * hR + ux * px, br[1] + vRy * padYFrac * hR + uy * px,
            bl[0] + vLx * padYFrac * hL - ux * px, bl[1] + vLy * padYFrac * hL - uy * px,
        )
        var s = (targetH / h).coerceIn(0.2f, 6f)
        val fullW = (w + 2 * px); val fullH = h * (1 + 2 * padYFrac)
        if (fullW * s > 3000f) s = 3000f / fullW
        val ow = (fullW * s).toInt().coerceAtLeast(1); val oh = (fullH * s).toInt().coerceAtLeast(1)
        val margin = (targetH * 0.3f).toInt().coerceAtLeast(8)

        fun render(scale: Float, paint: Paint): Bitmap {
            val ww = (fullW * scale).toInt().coerceAtLeast(1); val hh = (fullH * scale).toInt().coerceAtLeast(1)
            val out = Bitmap.createBitmap(ww, hh, Bitmap.Config.ARGB_8888)
            val m = android.graphics.Matrix()
            m.setPolyToPoly(srcPts, 0, floatArrayOf(0f, 0f, ww.toFloat(), 0f, ww.toFloat(), hh.toFloat(), 0f, hh.toFloat()), 0, 4)
            val c = Canvas(out)
            c.drawColor(android.graphics.Color.WHITE)
            c.drawBitmap(src, m, paint)
            return out
        }

        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val body: Bitmap = when (v.look) {
            Look.NORMAL -> render(s, paint)
            Look.SMOOTH -> {
                // 화면 픽셀 격자·물결무늬를 없애기 위해 작게 폈다가 다시 키움(부드럽게 흐림)
                val small = render(s * 0.45f, paint)
                Bitmap.createScaledBitmap(small, ow, oh, true).also { if (it !== small) small.recycle() }
            }
            Look.CONTRAST, Look.INVERT -> {
                val cm = ColorMatrix().apply { setSaturation(0f) }
                val k = if (v.look == Look.INVERT) -1.8f else 1.8f
                val t = if (v.look == Look.INVERT) (0.5f * 1.8f + 0.5f) * 255f else (-0.5f * k + 0.5f) * 255f
                cm.postConcat(ColorMatrix(floatArrayOf(k, 0f, 0f, 0f, t, 0f, k, 0f, 0f, t, 0f, 0f, k, 0f, t, 0f, 0f, 0f, 1f, 0f)))
                val plain = render(s, paint)
                val out = Bitmap.createBitmap(plain.width, plain.height, Bitmap.Config.ARGB_8888)
                Canvas(out).drawBitmap(plain, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(cm) })
                plain.recycle(); out
            }
        }
        // 흰 여백 (인식기가 가장자리 글자를 놓치지 않도록)
        val framed = Bitmap.createBitmap(body.width + margin * 2, body.height + margin * 2, Bitmap.Config.ARGB_8888)
        Canvas(framed).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(body, margin.toFloat(), margin.toFloat(), null) }
        body.recycle()
        return framed
    }

    /** 각인 문자 설정. 사람이 직접 고친 경우(fromRecognition=false) 글자별 확인 표시는 지움(직접 입력 = 확인한 것으로 봄) */
    fun setCode(text: String, fromRecognition: Boolean = false, clean: Boolean = false) {
        val v = if (clean) LabelName.clean(text, onlyAlnum.value) else text
        if (!fromRecognition && chars.value?.let { Consensus.text(it) } != v) chars.value = null
        code.value = v
        prefs.edit().putString("code", v).apply()
    }

    /** 글자 하나를 확인(또는 다른 글자로 교체) */
    fun confirmChar(index: Int, ch: Char?) {
        val list = chars.value ?: return
        if (index !in list.indices) return
        val newList = when (ch) {
            null -> list.filterIndexed { i, _ -> i != index } // 삭제
            else -> list.mapIndexed { i, vc -> if (i == index) vc.copy(ch = ch) else vc }
        }
        confirmed.value = if (ch == null) confirmed.value.filter { it != index }.map { if (it > index) it - 1 else it }.toSet()
        else confirmed.value + index
        chars.value = newList
        code.value = Consensus.text(newList)
        prefs.edit().putString("code", code.value).apply()
    }

    fun uncheckedCount(): Int = chars.value?.withIndex()?.count { (i, c) -> c.needsCheck && i !in confirmed.value } ?: 0

    fun setTemplate(t: String) { template.value = t; prefs.edit().putString("template", t).apply() }
    fun setDatePattern(p: String) { datePattern.value = p; prefs.edit().putString("datePattern", p).apply() }

    fun setOnlyAlnum(v: Boolean) {
        onlyAlnum.value = v
        prefs.edit().putBoolean("onlyAlnum", v).apply()
    }

    // ---------------- ③ 저장(이동) ----------------

    fun setFolder(uri: Uri) {
        runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        folder.value = uri
        prefs.edit().putString("folder", uri.toString()).apply()
    }

    fun folderName(): String? = folder.value?.let { u ->
        runCatching { DocumentFile.fromTreeUri(ctx, u)?.name }.getOrNull() ?: u.lastPathSegment
    }

    private fun extension(): String {
        val picked = productPicked.value ?: return "jpg"
        val name = runCatching { FileAccess.meta(ctx, picked).name }.getOrNull().orEmpty()
        return name.substringAfterLast('.', "").lowercase().takeIf { it.isNotEmpty() && it.length <= 5 } ?: "jpg"
    }

    fun fileNamePreview(): String = LabelName.fileName(code.value.ifBlank { "각인문자" }, date, extension(), template.value, datePattern.value)

    /** 저장: 고른 폴더(USB)에 새 이름으로 복사 → 크기 확인 → 휴대폰 쪽 원본 삭제 (= 잘라내기) */
    fun save(onNeedFolder: () -> Unit) = viewModelScope.launch {
        val tree = folder.value
        val src = productUri()
        when {
            src == null -> { message.value = "먼저 ① 제품 사진을 찍거나 선택하세요."; return@launch }
            code.value.isBlank() -> { message.value = "② 각인 문자를 인식하거나 직접 입력하세요."; return@launch }
            uncheckedCount() > 0 -> { message.value = "확인이 필요한 글자가 ${uncheckedCount()}개 있습니다.\n빨간색 글자를 눌러 사진과 비교한 뒤 맞는 글자를 골라 주세요."; return@launch }
            tree == null -> { onNeedFolder(); return@launch }
        }
        busy.value = Busy("USB로 옮기는 중…", 0f)
        try {
            val name = LabelName.fileName(code.value, date, extension(), template.value, datePattern.value)
            val written = withContext(Dispatchers.IO) {
                val dir = DocumentFile.fromTreeUri(ctx, tree!!)
                if (dir == null || !dir.exists() || !dir.canWrite()) throw FolderGone()
                val mime = if (name.endsWith(".png")) "image/png" else "image/jpeg"
                val dest = FileAccess.createInTree(ctx, tree, name, mime) ?: throw FolderGone()
                val total = runCatching { FileAccess.meta(ctx, src!!).size }.getOrDefault(-1L)
                val ins = ctx.contentResolver.openInputStream(src!!) ?: error("사진을 열 수 없습니다")
                val outs = ctx.contentResolver.openOutputStream(dest, "w") ?: throw FolderGone()
                ins.use { i -> outs.use { o -> FileAccess.copyWithProgress(i, o, total, { p -> busy.value = Busy("USB로 옮기는 중…", p) }) } }
                val size = runCatching { DocumentFile.fromSingleUri(ctx, dest)?.length() ?: -1L }.getOrDefault(-1L)
                if (total > 0 && size >= 0 && size != total) {
                    runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, dest) }
                    error("복사한 파일 크기가 원본과 다릅니다. USB 연결을 확인하세요.")
                }
                DocumentFile.fromSingleUri(ctx, dest)?.name ?: name
            }
            // 원본 삭제 (잘라내기)
            var moved = true
            productFile.value?.let { it.delete() }
            productPicked.value?.let { u -> moved = runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, u) }.getOrDefault(false) }
            saved.value = listOf(SavedItem(written, moved)) + saved.value
            resetForNext()
            message.value = "저장했습니다: $written" + if (!moved) "\n(고른 원본 사진은 이 앱이 지울 권한이 없어 휴대폰에 남아 있습니다)" else ""
        } catch (e: FolderGone) {
            message.value = "저장 폴더에 쓸 수 없습니다. USB가 연결돼 있는지 확인하고, 필요하면 저장 폴더를 다시 선택하세요."
        } catch (e: Throwable) {
            message.value = "저장 실패: ${e.message}"
        } finally { busy.value = null }
    }

    private class FolderGone : Exception()

    /** 다음 제품을 위해 초기화 */
    fun resetForNext() {
        productFile.value?.delete()
        productFile.value = null
        productPicked.value = null
        ocrBitmap.value = null
        lines.value = emptyList()
        selectedBox.value = null
        chars.value = null
        confirmed.value = emptySet()
        cropPreview.value = null
        charBoxes.value = null
        prefs.getString("ocrShot", null)?.let { File(it).delete() }
        prefs.edit().remove("product").remove("picked").remove("ocrShot").remove("code").apply()
        code.value = ""
        readCount.value = 0
    }

    // ---------------- 나가기 ----------------

    /** 나갈 때 갤러리 저장 여부를 물어볼 사진 (이 앱에서 직접 찍은 사진만. 갤러리에서 고른 사진은 이미 갤러리에 있음) */
    data class ExitPhoto(val file: File, val label: String, val galleryName: String)

    fun exitPhotos(): List<ExitPhoto> {
        val stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
        val out = ArrayList<ExitPhoto>()
        productFile.value?.takeIf { it.exists() }?.let {
            val name = if (code.value.isNotBlank()) LabelName.fileName(code.value, date, "jpg", template.value, datePattern.value) else "모두문서_$stamp.jpg"
            out += ExitPhoto(it, "① 저장할 사진 (금속 각인)", name)
        }
        prefs.getString("ocrShot", null)?.let(::File)?.takeIf { it.exists() }?.let {
            out += ExitPhoto(it, "② 글자 읽기용 사진 (모니터)", "모두문서_글자_$stamp.jpg")
        }
        return out
    }

    /** 고른 사진을 갤러리(사진/모두문서 폴더)에 저장한 뒤 화면을 비우고 [then] 실행 */
    fun saveToGalleryAndExit(photos: List<ExitPhoto>, then: () -> Unit) = viewModelScope.launch {
        busy.value = Busy("갤러리에 저장하는 중…")
        var failed = 0
        withContext(Dispatchers.IO) {
            for (p in photos) runCatching { saveToGallery(p.file, p.galleryName) }.onFailure { failed++ }
        }
        busy.value = null
        if (failed > 0) { message.value = "사진 ${failed}장을 갤러리에 저장하지 못했습니다. 저장 공간을 확인하세요."; return@launch }
        resetForNext()
        then()
    }

    private fun saveToGallery(src: File, name: String) {
        val cr = ctx.contentResolver
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name)
            put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, android.os.Environment.DIRECTORY_PICTURES + "/모두문서")
                put(android.provider.MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri = cr.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: error("저장 실패")
        try {
            (cr.openOutputStream(uri) ?: error("저장 실패")).use { o -> src.inputStream().use { it.copyTo(o) } }
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                cr.update(uri, android.content.ContentValues().apply { put(android.provider.MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            }
        } catch (e: Throwable) {
            runCatching { cr.delete(uri, null, null) }
            throw e
        }
    }

    /** 저장하지 않고 나가기: 찍은 임시 사진을 지우고 화면을 비움 */
    fun discardAndExit(then: () -> Unit) { resetForNext(); then() }

    override fun onCleared() { runCatching { recognizer.close() } }
}

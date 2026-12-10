package com.modudoc.app.feature.label

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.toArgb
import android.graphics.Bitmap
import android.graphics.RectF
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.modudoc.app.ui.components.BackTopBar
import com.modudoc.app.ui.components.BusyDialog
import com.modudoc.app.ui.components.MessageDialog
import com.modudoc.core.label.LabelName
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@Composable
fun LabelPhotoScreen(onBack: () -> Unit, vm: LabelPhotoViewModel = viewModel()) {
    val product by vm.productFile.collectAsState()
    val picked by vm.productPicked.collectAsState()
    val bmp by vm.ocrBitmap.collectAsState()
    val lines by vm.lines.collectAsState()
    val sel by vm.selectedBox.collectAsState()
    val code by vm.code.collectAsState()
    val onlyAlnum by vm.onlyAlnum.collectAsState()
    val folder by vm.folder.collectAsState()
    val busy by vm.busy.collectAsState()
    val msg by vm.message.collectAsState()
    val saved by vm.saved.collectAsState()
    val chars by vm.chars.collectAsState()
    val confirmed by vm.confirmed.collectAsState()
    val readCount by vm.readCount.collectAsState()
    val crop by vm.cropPreview.collectAsState()
    val charBoxes by vm.charBoxes.collectAsState()
    val template by vm.template.collectAsState()
    val datePattern by vm.datePattern.collectAsState()
    var showFormat by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf<Int?>(null) }

    val takeProduct = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { vm.onProductCaptured(it) }
    val takeOcr = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { vm.onOcrCaptured(it) }
    val pickProduct = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::onProductPicked) }
    // ② 글자 읽기용 사진을 갤러리에서 고르기 (이 사진은 읽기만 하고 저장·삭제하지 않음)
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scanOcr = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult.fromActivityResultIntent(res.data)
            ?.pages?.firstOrNull()?.imageUri?.let { vm.recognizePhoto(it) }
    }
    val pickOcr = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { u -> vm.recognizePhoto(u) } }
    var saveAfterFolder by remember { mutableStateOf(false) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u ->
        if (u != null) { vm.setFolder(u); if (saveAfterFolder) vm.save {} }
        saveAfterFolder = false
    }
    val launchCamera: (() -> Unit) -> Unit = { block ->
        try { block() } catch (e: android.content.ActivityNotFoundException) { vm.message.value = "카메라 앱을 찾을 수 없습니다. [갤러리]로 사진을 선택하세요." }
    }
    val productUri = product?.let { android.net.Uri.fromFile(it) } ?: picked

    // 나가기: 이 앱에서 찍은 사진이 있으면 갤러리 저장 여부를 묻고, 나간 뒤에는 화면을 비움(다시 들어오면 빈 상태)
    var exitAsk by remember { mutableStateOf<List<LabelPhotoViewModel.ExitPhoto>?>(null) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val photos = exitAsk.orEmpty()
        exitAsk = null
        if (ok) vm.saveToGalleryAndExit(photos, onBack) else vm.message.value = "저장 권한이 없어 갤러리에 저장하지 못했습니다."
    }
    val exit: () -> Unit = {
        val photos = vm.exitPhotos()
        if (photos.isEmpty()) vm.discardAndExit(onBack) else exitAsk = photos
    }
    androidx.activity.compose.BackHandler(enabled = busy == null) { exit() }

    Scaffold(topBar = { BackTopBar("각인 사진 정리", exit) }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 저장 위치
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Usb, null)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text("저장 위치", style = MaterialTheme.typography.labelMedium)
                        Text(folder?.let { vm.folderName() ?: "선택됨" } ?: "아직 선택 안 함", fontWeight = FontWeight.Bold)
                        if (folder == null) Text("USB를 꽂고 [선택]에서 USB 드라이브(폴더)를 고르세요. 한 번 고르면 기억합니다.", style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { pickFolder.launch(null) }) { Text(if (folder == null) "선택" else "변경") }
                }
            }

            // ① 제품 사진
            Step("① 저장할 사진", done = productUri != null) {
                if (productUri != null) AsyncImage(
                    model = productUri, contentDescription = "저장할 사진", contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { launchCamera { takeProduct.launch(vm.newCaptureTarget("product").second) } }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.CameraAlt, null, Modifier.size(18.dp)); Text(if (productUri == null) " 사진 찍기" else " 다시 찍기")
                    }
                    OutlinedButton(onClick = { pickProduct.launch(arrayOf("image/*")) }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.PhotoLibrary, null, Modifier.size(18.dp)); Text(" 갤러리")
                    }
                }
            }

            // ② 각인 문자 인식
            Step("② 각인 문자 인식 (모니터 화면 촬영)", done = code.isNotBlank()) {
                if (bmp == null) Text(
                    "모니터 찍는 요령\n• 글자가 사진 가로의 절반 이상 차도록 가까이 (기울어지거나 옆에서 찍어도 자동 보정)\n• 천장 조명이 화면에 비치지 않게 각도 조절\n• 물결무늬(줄무늬)가 보이면 조금 물러나거나 기울여서 다시\n• 흔들리지 않게 화면을 탭해 초점을 맞춘 뒤 촬영",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { launchCamera { takeOcr.launch(vm.newCaptureTarget("ocr").second) } }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.CameraAlt, null, Modifier.size(18.dp)); Text(" 모니터 찍기")
                    }
                    OutlinedButton(onClick = { pickOcr.launch(arrayOf("image/*")) }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.PhotoLibrary, null, Modifier.size(18.dp)); Text(" 갤러리")
                    }
                }
                // 옆에서·비스듬히 찍을 수밖에 없을 때: 화면 네 모서리를 찾아 반듯하게 펴 주는 스캐너(휴대폰 안에서 처리)
                OutlinedButton(onClick = {
                    val act = ctx as? android.app.Activity
                    if (act == null) return@OutlinedButton
                    val opts = com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.Builder()
                        .setGalleryImportAllowed(false).setPageLimit(1)
                        .setResultFormats(com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                        .setScannerMode(com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.SCANNER_MODE_BASE)
                        .build()
                    com.google.mlkit.vision.documentscanner.GmsDocumentScanning.getClient(opts).getStartScanIntent(act)
                        .addOnSuccessListener { sender -> scanOcr.launch(androidx.activity.result.IntentSenderRequest.Builder(sender).build()) }
                        .addOnFailureListener { vm.message.value = "스캐너를 열 수 없습니다(Google Play 서비스 필요). [모니터 찍기]를 사용하세요." }
                }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.CameraAlt, null, Modifier.size(18.dp)); Text(" 비스듬히 찍을 때: 화면 모서리 맞춰 찍기")
                }
                TextButton(onClick = vm::recognizeProduct, enabled = productUri != null) {
                    Icon(Icons.Default.TextFields, null, Modifier.size(18.dp)); Text(" ① 사진에서 바로 글자 읽기")
                }
                bmp?.let { b ->
                    Text(
                        "• 글자 줄을 탭하면 그 줄을 읽습니다 (S/N:, 제조번호 같은 항목 이름은 자동으로 뺌)\n• 손가락으로 드래그해 네모를 그리면 그 영역만 다시 읽습니다\n• 두 손가락으로 확대/이동",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OcrPicker(b, lines, sel, onTap = vm::selectLine, onRegion = vm::recognizeRegion)
                    val cands = remember(lines) { lines.filter { LabelName.clean(it.text).length >= 4 }.sortedByDescending { it.score }.take(8) }
                    if (cands.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(cands) { l ->
                            FilterChip(selected = sel == l.box, onClick = { vm.selectLine(l) }, label = { Text(l.text, maxLines = 1) })
                        }
                    }
                }
                chars?.let { list ->
                    val unchecked = list.withIndex().count { (i, c) -> c.needsCheck && i !in confirmed }
                    Text(
                        if (unchecked == 0) "✔ ${readCount}번 읽어 모든 글자가 똑같이 읽혔거나 확인을 마쳤습니다. 그래도 사진과 바로 아래 글자를 한 번 더 비교해 주세요."
                        else "⚠ 확인이 필요한 글자 ${unchecked}개 (빨간색). 눌러서 사진과 비교해 맞는 글자를 고르세요.",
                        color = if (unchecked == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold,
                    )
                }
                crop?.let { c ->
                    Text("사진 ↕ 인식한 글자 (위아래로 비교)", style = MaterialTheme.typography.labelMedium)
                    CompareStrip(c, chars, code, charBoxes, confirmed) { checking = it }
                }
                if (crop == null) chars?.let { list -> CharStrip(list, confirmed) { checking = it } }
                OutlinedTextField(
                    value = code, onValueChange = { vm.setCode(it.uppercase()) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text("각인 문자 (직접 고칠 수 있음)") },
                    supportingText = { Text("${code.length}자리 · 직접 고치면 그 내용 그대로 저장됩니다") },
                    textStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace, letterSpacing = 1.sp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(onlyAlnum, { vm.setOnlyAlnum(it); if (code.isNotEmpty()) vm.setCode(code, clean = true) })
                    Text("영문·숫자만 남기기 (공백·기호 제거)", style = MaterialTheme.typography.bodyMedium)
                }
            }

            // ③ 저장
            Step("③ 이름 바꿔 USB로 옮기기", done = false) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("파일 이름", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { showFormat = !showFormat }) { Text(if (showFormat) "형식 닫기" else "이름 형식 바꾸기") }
                }
                Text(vm.fileNamePreview(), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                if (showFormat) {
                    OutlinedTextField(
                        template, vm::setTemplate, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        label = { Text("이름 형식") },
                        supportingText = { Text("{문자} = 각인 문자, {날짜} = 오늘 날짜. 기본: {문자} [{날짜}]") },
                    )
                    Text("날짜 모양", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(LabelName.DATE_PATTERNS) { p ->
                            FilterChip(datePattern == p, { vm.setDatePattern(p) }, label = { Text(LabelName.dateText(vm.date, p)) })
                        }
                    }
                    TextButton(onClick = { vm.setTemplate(LabelName.DEFAULT_TEMPLATE); vm.setDatePattern(LabelName.DEFAULT_DATE_PATTERN) }) { Text("기본값으로") }
                }
                Button(
                    onClick = { vm.save { saveAfterFolder = true; pickFolder.launch(null) } },
                    enabled = productUri != null && code.isNotBlank(), modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Icon(Icons.Default.Usb, null); Text("  저장하고 휴대폰에서 지우기", fontSize = 16.sp) }
                Text("휴대폰 쪽 사진은 USB에 제대로 저장된 것을 확인한 뒤에만 지웁니다(잘라내기). 저장 후 바로 다음 제품을 찍을 수 있습니다.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (productUri != null || bmp != null) TextButton(onClick = vm::resetForNext) { Text("처음부터 다시") }
            }

            if (saved.isNotEmpty()) {
                Text("이번에 저장한 파일 (${saved.size}개)", style = MaterialTheme.typography.titleSmall)
                saved.forEach { s ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Text("  ${s.name}" + if (!s.movedOriginal) "  (원본 남음)" else "", style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }
    BusyDialog(busy)
    MessageDialog("각인 사진 정리", msg) { vm.message.value = null }
    exitAsk?.let { photos ->
        var checked by remember(photos) { mutableStateOf(photos.map { true }) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { exitAsk = null },
            title = { Text("사진을 갤러리에 저장할까요?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("이 화면에서 찍은 사진은 나가면 지워집니다. 저장할 사진을 고르세요.", style = MaterialTheme.typography.bodyMedium)
                    photos.forEachIndexed { i, p ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { checked = checked.toMutableList().also { it[i] = !it[i] } }) {
                            Checkbox(checked[i], { v -> checked = checked.toMutableList().also { it[i] = v } })
                            Column {
                                Text(p.label)
                                Text(p.galleryName, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            }
                        }
                    }
                    Text("저장 위치: 갤러리 › 모두문서 폴더", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(enabled = checked.any { it }, onClick = {
                    val sel = photos.filterIndexed { i, _ -> checked[i] }
                    if (android.os.Build.VERSION.SDK_INT < 29 && androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        exitAsk = sel
                        askPermission.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    } else {
                        exitAsk = null
                        vm.saveToGalleryAndExit(sel, onBack)
                    }
                }) { Text("저장하고 나가기") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { exitAsk = null }) { Text("취소") }
                    TextButton(onClick = { exitAsk = null; vm.discardAndExit(onBack) }) { Text("저장 안 함") }
                }
            },
        )
    }
    val list = chars
    checking?.takeIf { list != null && it in list.indices }?.let { i ->
        CharCheckDialog(i, list!![i], crop, onPick = { vm.confirmChar(i, it); checking = null }, onDismiss = { checking = null })
    }
}

/**
 * 확대 사진 바로 밑에, 같은 크기의 칸에 인식한 글자를 사진 속 글자와 같은 자리·같은 크기로 그려
 * 위아래로 겹쳐 보듯 비교. 빨강 = 확인 필요, 초록 = 확인함. 글자를 누르면 확인 창.
 * (직접 고쳐서 글자 수가 달라지면 사진 속 글자 높이로 고르게 펼쳐 표시)
 */
@Composable
internal fun CompareStrip(
    crop: Bitmap, list: List<com.modudoc.core.label.VotedChar>?, code: String, boxes: List<android.graphics.RectF>?,
    confirmed: Set<Int>, onClick: (Int) -> Unit,
) {
    val aspect = (crop.width.toFloat() / crop.height).coerceIn(1.5f, 12f)
    val shown: List<Char> = list?.map { it.ch } ?: code.toList()
    // 글자 칸: 사진에서 찾은 위치 그대로. 높이·기준선은 전체 글자의 중간값으로 맞춰 들쭉날쭉하지 않게
    val cells: List<android.graphics.RectF> = remember(shown, boxes) {
        val n = shown.size.coerceAtLeast(1)
        val good = boxes?.takeIf { it.size == shown.size }
        val top = good?.map { it.top }?.sorted()?.get(good.size / 2) ?: 0.3f
        val bottom = good?.map { it.bottom }?.sorted()?.get(good.size / 2) ?: 0.7f
        if (good != null) good.map { android.graphics.RectF(it.left, top, it.right, bottom) }
        else {
            val l0 = 0.06f; val span = 0.88f
            List(shown.size) { i -> android.graphics.RectF(l0 + span * i / n + 0.004f, top, l0 + span * (i + 1) / n - 0.004f, bottom) }
        }
    }
    val warnBg = Color(0xFFFFCDD2).toArgb(); val warnFg = Color(0xFFC62828).toArgb()
    val okLine = Color(0xFF34A853).toArgb(); val ink = Color(0xFF1A1A1A).toArgb()
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(Color.White)) {
        androidx.compose.foundation.Image(
            crop.asImageBitmap(), contentDescription = "선택한 각인 부분", contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxWidth().aspectRatio(aspect),
        )
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFFB0B0B0)))
        androidx.compose.foundation.Canvas(
            Modifier.fillMaxWidth().aspectRatio(aspect).background(Color(0xFFF1F1F1))
                .then(if (list != null) Modifier.pointerInput(cells) {
                    detectTapGestures { p ->
                        val fx = p.x / size.width
                        val i = cells.indices.minByOrNull { kotlin.math.abs(cells[it].centerX() - fx) }
                        if (i != null) onClick(i)
                    }
                } else Modifier),
        ) {
            val w = size.width; val h = size.height
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
            }
            val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            val tb = android.graphics.Rect()
            drawIntoCanvas { cv ->
                val nc = cv.nativeCanvas
                shown.forEachIndexed { i, ch ->
                    val r = cells.getOrNull(i) ?: return@forEachIndexed
                    val l = r.left * w; val rt = r.right * w; val t = r.top * h; val b = r.bottom * h
                    val vc = list?.getOrNull(i)
                    val warn = vc != null && vc.needsCheck && i !in confirmed
                    val ok = i in confirmed
                    if (warn) { fill.style = android.graphics.Paint.Style.FILL; fill.color = warnBg; nc.drawRect(l - 2f, t - 6f, rt + 2f, b + 6f, fill) }
                    // 글자 모양의 실제 높이·너비를 사진 속 글자 칸에 꼭 맞게
                    val s = ch.toString()
                    paint.textSize = 100f; paint.textScaleX = 1f
                    paint.getTextBounds(s, 0, 1, tb)
                    val gh = tb.height().coerceAtLeast(1); val gw = tb.width().coerceAtLeast(1)
                    val size = 100f * (b - t) / gh
                    paint.textSize = size
                    val k = size / 100f
                    paint.textScaleX = ((rt - l) / (gw * k)).coerceIn(0.5f, 1.6f)
                    val drawnW = gw * k * paint.textScaleX
                    val x = (l + rt) / 2f - drawnW / 2f - tb.left * k * paint.textScaleX
                    val y = b - tb.bottom * k
                    paint.color = if (warn) warnFg else ink
                    nc.drawText(s, x, y, paint)
                    if (ok) {
                        fill.style = android.graphics.Paint.Style.STROKE; fill.strokeWidth = 3f; fill.color = okLine
                        nc.drawRect(l - 2f, t - 6f, rt + 2f, b + 6f, fill)
                    }
                }
            }
        }
    }
}

/** 글자를 한 칸씩 보여 줌. 빨강 = 확인 필요, 초록 테두리 = 확인함, 점선 밑줄 = 모양이 비슷한 글자 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun CharStrip(list: List<com.modudoc.core.label.VotedChar>, confirmed: Set<Int>, onClick: (Int) -> Unit) {
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        list.forEachIndexed { i, c ->
            val warn = c.needsCheck && i !in confirmed
            val ok = i in confirmed
            Box(
                Modifier.size(width = 30.dp, height = 40.dp).clip(RoundedCornerShape(4.dp))
                    .background(if (warn) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                    .androidxBorder(if (ok) Color(0xFF34A853) else if (warn) MaterialTheme.colorScheme.error else Color.Transparent)
                    .androidxClick { onClick(i) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    c.ch.toString(), fontFamily = FontFamily.Monospace, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    color = if (warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
                Text("${i + 1}", fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.BottomEnd).padding(end = 2.dp))
            }
        }
    }
}

private fun Modifier.androidxBorder(color: Color) =
    if (color == Color.Transparent) this else this.border(2.dp, color, RoundedCornerShape(4.dp))

private fun Modifier.androidxClick(onClick: () -> Unit) = this.clickable(onClick = onClick)

/** 글자 하나 확인: 사진과 비교해 맞는 글자를 고르거나 삭제 */
@Composable
private fun CharCheckDialog(index: Int, c: com.modudoc.core.label.VotedChar, crop: Bitmap?, onPick: (Char?) -> Unit, onDismiss: () -> Unit) {
    var custom by remember { mutableStateOf("") }
    val options = (listOf(c.ch) + c.alternatives.filter { it != '∅' } + com.modudoc.core.label.Consensus.lookalikes(c.ch)).distinct()
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${index + 1}번째 글자 확인") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                crop?.let {
                    androidx.compose.foundation.Image(it.asImageBitmap(), null, contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().height(80.dp).background(Color.White))
                }
                Text(
                    buildString {
                        append("${c.total}번 중 ${c.votes}번 '${c.ch}'(으)로 읽었습니다.")
                        val alts = c.alternatives.filter { it != '∅' }
                        if (alts.isNotEmpty()) append("\n다르게 읽힌 글자: ${alts.joinToString(", ")}")
                        if ('∅' in c.alternatives) append("\n일부 읽기에서는 이 글자가 빠졌습니다.")
                        if (c.minConf in 0f..com.modudoc.core.label.VotedChar.LOW_CONF) append("\n인식 확신도가 낮습니다.")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text("사진을 보고 맞는 글자를 누르세요", style = MaterialTheme.typography.labelMedium)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    options.forEach { o ->
                        OutlinedButton(onClick = { onPick(o) }) { Text(o.toString(), fontFamily = FontFamily.Monospace, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(custom, { custom = it.uppercase().take(1) }, singleLine = true, label = { Text("직접 입력") }, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false))
                    TextButton(onClick = { custom.firstOrNull()?.let(onPick) }, enabled = custom.isNotEmpty()) { Text("적용") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("닫기") } },
        dismissButton = { TextButton(onClick = { onPick(null) }) { Text("이 글자 삭제", color = MaterialTheme.colorScheme.error) } },
    )
}

@Composable
private fun Step(title: String, done: Boolean, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (done) Icon(Icons.Default.CheckCircle, "완료", tint = MaterialTheme.colorScheme.primary)
            }
            content()
        }
    }
}

/**
 * 글자 사진 + 인식된 줄 상자. 탭 = 줄 선택, 한 손가락 드래그 = 영역 지정, 두 손가락 = 확대/이동.
 * 좌표: 화면 = 비트맵 × k + t
 */
@Composable
private fun OcrPicker(bmp: Bitmap, lines: List<OcrLine>, selected: RectF?, onTap: (OcrLine) -> Unit, onRegion: (RectF) -> Unit) {
    val image: ImageBitmap = remember(bmp) { bmp.asImageBitmap() }
    val slop = LocalViewConfiguration.current.touchSlop
    BoxWithConstraints(Modifier.fillMaxWidth().height(380.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black)) {
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        val fit = min(w / bmp.width, h / bmp.height)
        var k by remember(bmp, w, h) { mutableFloatStateOf(fit) }
        var t by remember(bmp, w, h) { mutableStateOf(Offset((w - bmp.width * fit) / 2, (h - bmp.height * fit) / 2)) }
        var drag by remember { mutableStateOf<Pair<Offset, Offset>?>(null) }
        val currentLines by androidx.compose.runtime.rememberUpdatedState(lines)

        Canvas(
            Modifier.fillMaxSize().pointerInput(bmp, w, h) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    var mode = 0 // 0 탭, 1 영역, 2 확대/이동
                    var cur = down.position
                    do {
                        val ev = awaitPointerEvent()
                        val pressed = ev.changes.filter { it.pressed }
                        if (pressed.size >= 2) {
                            mode = 2; drag = null
                            val z = ev.calculateZoom(); val c = ev.calculateCentroid(); val p = ev.calculatePan()
                            val nk = (k * z).coerceIn(fit * 0.8f, fit * 10f)
                            if (c != Offset.Unspecified) t = c - (c - t) * (nk / k) + p
                            k = nk
                        } else if (pressed.size == 1 && mode != 2) {
                            cur = pressed[0].position
                            if (mode == 0 && (cur - down.position).getDistance() > slop) mode = 1
                            if (mode == 1) drag = down.position to cur
                        }
                        ev.changes.forEach { it.consume() }
                    } while (ev.changes.any { it.pressed })
                    fun toBmp(o: Offset) = (o - t) / k
                    when (mode) {
                        0 -> {
                            val p = toBmp(down.position)
                            val tol = 16f / k
                            val hit = currentLines.filter { l ->
                                p.x >= l.box.left - tol && p.x <= l.box.right + tol && p.y >= l.box.top - tol && p.y <= l.box.bottom + tol
                            }.minByOrNull { it.box.width() * it.box.height() }
                                ?: currentLines.minByOrNull { l -> abs(l.box.centerY() - p.y) + max(0f, max(l.box.left - p.x, p.x - l.box.right)) }
                                    ?.takeIf { l -> abs(l.box.centerY() - p.y) < l.box.height() * 1.5f + 40f / k }
                            hit?.let(onTap)
                        }
                        1 -> {
                            val a = toBmp(down.position); val b = toBmp(cur)
                            drag = null
                            onRegion(RectF(min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y)))
                        }
                    }
                }
            },
        ) {
            drawImage(
                image, dstOffset = IntOffset(t.x.toInt(), t.y.toInt()),
                dstSize = IntSize((bmp.width * k).toInt().coerceAtLeast(1), (bmp.height * k).toInt().coerceAtLeast(1)),
            )
            fun r(b: RectF): Pair<Offset, Size> = Offset(b.left * k + t.x, b.top * k + t.y) to Size(b.width() * k, b.height() * k)
            lines.forEach { l ->
                val (o, s) = r(l.box)
                drawRect(if (l.score >= 10) Color(0xFF34A853) else Color(0xFFFFC107), o, s, style = Stroke(2.dp.toPx()))
            }
            selected?.let { b ->
                val (o, s) = r(b)
                drawRect(Color(0x552196F3), o, s)
                drawRect(Color(0xFF2196F3), o, s, style = Stroke(3.dp.toPx()))
            }
            drag?.let { (a, b) ->
                val o = Offset(min(a.x, b.x), min(a.y, b.y))
                val s = Size(abs(a.x - b.x), abs(a.y - b.y))
                drawRect(Color(0x33FF5722), o, s)
                drawRect(Color(0xFFFF5722), o, s, style = Stroke(2.dp.toPx()))
            }
        }
    }
}

package com.modudoc.app.feature.annotate

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.modudoc.app.data.DocumentOpener
import com.modudoc.app.data.FileAccess
import com.modudoc.app.data.OpenedDoc
import com.modudoc.app.feature.pdftools.PdfOps
import com.modudoc.app.feature.viewer.PdfPages
import com.modudoc.app.ui.components.BackTopBar
import com.modudoc.app.ui.components.Busy
import com.modudoc.app.ui.components.BusyDialog
import com.modudoc.app.ui.components.CenterMessage
import com.modudoc.app.ui.components.MessageDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class AnnotTool(val label: String) { NONE("보기"), PEN("펜"), HIGHLIGHT("형광펜"), NOTE("메모"), SIGN("서명") }

class AnnotateViewModel(app: Application) : AndroidViewModel(app) {
    val busy = MutableStateFlow<Busy?>(null)
    val message = MutableStateFlow<String?>(null)
    val error = MutableStateFlow<String?>(null)
    val page = MutableStateFlow(0)
    val pages = MutableStateFlow<PdfPages?>(null)
    /** 페이지별 주석 (변경 시 새 맵으로 교체해 화면 갱신) */
    val annots = MutableStateFlow<Map<Int, List<Annot>>>(emptyMap())
    var doc: OpenedDoc? = null
        private set

    fun start(uri: String) {
        if (doc != null) return
        viewModelScope.launch {
            busy.value = Busy("PDF를 여는 중…")
            try {
                val d = DocumentOpener.open(getApplication(), uri, recordRecent = false)
                doc = d
                pages.value = withContext(Dispatchers.IO) { PdfPages(d.file) }
            } catch (e: SecurityException) {
                error.value = "암호가 걸린 PDF입니다. PDF 도구에서 암호를 해제한 뒤 사용하세요."
            } catch (e: Throwable) { error.value = "열 수 없습니다: ${e.message}" } finally { busy.value = null }
        }
    }

    fun add(a: Annot) { val p = page.value; annots.value = annots.value + (p to (annots.value[p].orEmpty() + a)) }
    fun undo() { val p = page.value; annots.value[p]?.let { if (it.isNotEmpty()) annots.value = annots.value + (p to it.dropLast(1)) } }
    fun replaceLast(a: Annot) { val p = page.value; annots.value[p]?.let { annots.value = annots.value + (p to (it.dropLast(1) + a)) } }

    fun save(dest: Uri?) = viewModelScope.launch {
        val d = doc ?: return@launch
        val all = annots.value.filterValues { it.isNotEmpty() }
        if (all.isEmpty()) { message.value = "추가한 주석이 없습니다."; return@launch }
        busy.value = Busy("주석을 PDF에 넣는 중…", 0f)
        try {
            val out = File(getApplication<Application>().cacheDir, "export/annot_${System.nanoTime()}.pdf").apply { parentFile?.mkdirs() }
            withContext(Dispatchers.IO) {
                PdfOps.load(d.file).use { pd ->
                    all.entries.forEachIndexed { k, (pi, list) ->
                        val pg = pd.getPage(pi)
                        val (pw, ph) = PdfOps.displaySize(pg)
                        val bw = 1600; val bh = (bw * ph / pw).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                        AnnotRenderer.draw(android.graphics.Canvas(bmp), list, bw.toFloat(), bh.toFloat())
                        PdfOps.overlayBitmap(pd, pg, bmp)
                        bmp.recycle()
                        busy.value = Busy("주석을 PDF에 넣는 중…", (k + 1f) / all.size)
                    }
                    pd.save(out)
                }
            }
            try { FileAccess.writeFileToUri(getApplication(), out, dest ?: d.uri) }
            catch (e: Throwable) { if (dest == null) throw IllegalStateException("원본에 쓸 수 없습니다. '다른 이름으로 저장'을 사용하세요.") else throw e }
            finally { out.delete() }
            annots.value = emptyMap()
            message.value = "주석을 넣어 저장했습니다."
        } catch (e: Throwable) { message.value = "저장 실패: ${e.message}" } finally { busy.value = null }
    }

    override fun onCleared() { pages.value?.close() }
}

private val PEN_COLORS = listOf(Color.Black, Color(0xFFE53935), Color(0xFF1E88E5), Color(0xFF43A047))
private val HL_COLORS = listOf(Color(0xFFFFEB3B), Color(0xFF76FF03), Color(0xFFFF80AB), Color(0xFF40C4FF))

@Composable
fun AnnotateScreen(uri: String, onBack: () -> Unit, vm: AnnotateViewModel = viewModel(key = "annot:$uri")) {
    val ctx = LocalContext.current
    LaunchedEffect(uri) { vm.start(uri) }
    val busy by vm.busy.collectAsState()
    val msg by vm.message.collectAsState()
    val err by vm.error.collectAsState()
    val pages by vm.pages.collectAsState()
    val pageIdx by vm.page.collectAsState()
    val annots by vm.annots.collectAsState()
    var tool by remember { mutableStateOf(AnnotTool.PEN) }
    var penColor by remember { mutableStateOf(PEN_COLORS[0]) }
    var hlColor by remember { mutableStateOf(HL_COLORS[0]) }
    var width by remember { mutableStateOf(0.004f) }
    var sigWidth by remember { mutableStateOf(0.3f) }
    var noteAt by remember { mutableStateOf<Offset?>(null) }
    var selectedSig by remember { mutableStateOf<File?>(null) }
    var chooseSig by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val current = remember { mutableStateListOf<Pair<Float, Float>>() }
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { it?.let { d -> vm.save(d) } }

    Scaffold(
        topBar = {
            BackTopBar("주석·서명", onBack) {
                IconButton(onClick = vm::undo) { Icon(Icons.AutoMirrored.Filled.Undo, "되돌리기") }
                TextButton(onClick = { menu = true }) { Text("저장") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text("원본에 저장") }, onClick = { menu = false; vm.save(null) })
                    DropdownMenuItem(text = { Text("다른 이름으로 저장") }, onClick = { menu = false; saveAs.launch(FileAccess.baseName(vm.doc?.name ?: "문서") + "_서명.pdf") })
                }
            }
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.fillMaxWidth().padding(8.dp)) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AnnotTool.entries.forEach { t -> FilterChip(tool == t, { tool = t; if (t == AnnotTool.SIGN && selectedSig == null) chooseSig = true }, label = { Text(t.label) }) }
                    }
                    when (tool) {
                        AnnotTool.PEN, AnnotTool.HIGHLIGHT -> Row(verticalAlignment = Alignment.CenterVertically) {
                            (if (tool == AnnotTool.PEN) PEN_COLORS else HL_COLORS).forEach { c ->
                                val sel = if (tool == AnnotTool.PEN) penColor == c else hlColor == c
                                Box(Modifier.padding(4.dp).size(28.dp).clip(CircleShape).background(c)
                                    .border(if (sel) 3.dp else 1.dp, if (sel) MaterialTheme.colorScheme.primary else Color.Gray, CircleShape)
                                    .clickable { if (tool == AnnotTool.PEN) penColor = c else hlColor = c })
                            }
                            Slider(width, { width = it }, valueRange = 0.0015f..0.012f, modifier = Modifier.weight(1f).padding(start = 8.dp))
                        }
                        AnnotTool.SIGN -> Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { chooseSig = true }) { Text("서명 선택") }
                            Text("크기", style = MaterialTheme.typography.labelMedium)
                            Slider(sigWidth, {
                                sigWidth = it
                                (annots[pageIdx]?.lastOrNull() as? Annot.Signature)?.let { s -> vm.replaceLast(s.copy(w = it)) }
                            }, valueRange = 0.1f..0.7f, modifier = Modifier.weight(1f))
                        }
                        AnnotTool.NOTE -> Text("메모를 넣을 위치를 누르세요.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp))
                        AnnotTool.NONE -> {}
                    }
                    pages?.let { p ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                            IconButton(onClick = { vm.page.value = (pageIdx - 1).coerceAtLeast(0) }, enabled = pageIdx > 0) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "이전 쪽") }
                            Text("${pageIdx + 1} / ${p.count}")
                            IconButton(onClick = { vm.page.value = (pageIdx + 1).coerceAtMost(p.count - 1) }, enabled = pageIdx < p.count - 1) { Icon(Icons.AutoMirrored.Filled.ArrowForward, "다음 쪽") }
                        }
                    }
                }
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad).background(Color(0xFF5F6368)), contentAlignment = Alignment.Center) {
            val p = pages
            when {
                err != null -> CenterMessage(err!!, Color.White)
                p != null -> {
                    val (pw, ph) = p.sizes[pageIdx]
                    var bmp by remember(pageIdx) { mutableStateOf<Bitmap?>(null) }
                    LaunchedEffect(pageIdx) { bmp = p.render(pageIdx, 1400) }
                    Box(Modifier.padding(8.dp).aspectRatio(pw.toFloat() / ph).background(Color.White)) {
                        bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
                        val list = annots[pageIdx].orEmpty()
                        Canvas(
                            Modifier.fillMaxSize()
                                .pointerInput(tool, pageIdx, penColor, hlColor, width) {
                                    if (tool == AnnotTool.PEN || tool == AnnotTool.HIGHLIGHT) detectDragGestures(
                                        onDragStart = { o -> current.clear(); current.add(o.x / size.width to o.y / size.height) },
                                        onDrag = { ch, _ -> current.add(ch.position.x / size.width to ch.position.y / size.height) },
                                        onDragEnd = {
                                            val hl = tool == AnnotTool.HIGHLIGHT
                                            vm.add(Annot.Stroke(current.toList(), (if (hl) hlColor else penColor).toArgb(), if (hl) width * 4 else width, hl))
                                            current.clear()
                                        },
                                    )
                                }
                                .pointerInput(tool, pageIdx, selectedSig, sigWidth) {
                                    detectTapGestures { o ->
                                        val x = o.x / size.width; val y = o.y / size.height
                                        when (tool) {
                                            AnnotTool.NOTE -> noteAt = Offset(x, y)
                                            AnnotTool.SIGN -> selectedSig?.let { f ->
                                                val b = AnnotRenderer.sigBitmap(f.path) ?: return@let
                                                val aspect = b.width.toFloat() / b.height
                                                val pageAspect = size.width.toFloat() / size.height
                                                // 정규화 높이 = 너비 × (페이지 가로세로비 ÷ 서명 가로세로비)
                                                val hNorm = sigWidth * pageAspect / aspect
                                                vm.add(Annot.Signature(f.path, (x - sigWidth / 2).coerceIn(0f, 1f - sigWidth), (y - hNorm / 2).coerceAtLeast(0f), sigWidth, aspect))
                                            }
                                            else -> {}
                                        }
                                    }
                                },
                        ) {
                            drawIntoCanvas { AnnotRenderer.draw(it.nativeCanvas, list, size.width, size.height) }
                            if (current.size > 1) {
                                val hl = tool == AnnotTool.HIGHLIGHT
                                for (i in 1 until current.size) drawLine(
                                    (if (hl) hlColor.copy(alpha = 0.35f) else penColor),
                                    Offset(current[i - 1].first * size.width, current[i - 1].second * size.height),
                                    Offset(current[i].first * size.width, current[i].second * size.height),
                                    strokeWidth = (if (hl) width * 4 else width) * size.width, cap = StrokeCap.Round,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    noteAt?.let { pos ->
        var text by remember { mutableStateOf("") }
        var big by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { noteAt = null },
            title = { Text("텍스트 메모") },
            text = { Column { OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth()); Row(verticalAlignment = Alignment.CenterVertically) { FilterChip(big, { big = !big }, label = { Text("크게") }) } } },
            confirmButton = { TextButton(onClick = {
                if (text.isNotBlank()) vm.add(Annot.Note(pos.x, pos.y, text, if (big) 0.035f else 0.022f, penColor.toArgb()))
                noteAt = null
            }) { Text("넣기") } },
            dismissButton = { TextButton(onClick = { noteAt = null }) { Text("취소") } },
        )
    }
    if (chooseSig) SignatureChooser(onPick = { selectedSig = it; chooseSig = false; tool = AnnotTool.SIGN }, onDismiss = { chooseSig = false })
    BusyDialog(busy)
    MessageDialog("주석·서명", msg) { vm.message.value = null }
}

/** 저장된 서명 선택 / 새로 그리기 / 삭제 */
@Composable
private fun SignatureChooser(onPick: (File) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var list by remember { mutableStateOf(SignatureStore.list(ctx)) }
    var drawing by remember { mutableStateOf(list.isEmpty()) }
    if (drawing) {
        SignaturePad(onDone = { strokes ->
            SignatureStore.save(ctx, strokes, android.graphics.Color.BLACK)?.let { onPick(it) } ?: run { drawing = false }
        }, onCancel = { if (list.isEmpty()) onDismiss() else drawing = false })
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("서명 선택") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                list.forEach { f ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().border(1.dp, Color.LightGray).clickable { onPick(f) }.padding(6.dp)) {
                        AnnotRenderer.sigBitmap(f.path)?.let { Image(it.asImageBitmap(), "서명", Modifier.height(48.dp).weight(1f)) }
                        IconButton(onClick = { SignatureStore.delete(f); list = SignatureStore.list(ctx) }) { Icon(Icons.Default.Delete, "삭제") }
                    }
                }
                Text("서명은 이 기기에만 저장되며 다음에 다시 쓸 수 있습니다.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { drawing = true }) { Text("새 서명 그리기") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("닫기") } },
    )
}

@Composable
private fun SignaturePad(onDone: (List<List<Pair<Float, Float>>>) -> Unit, onCancel: () -> Unit) {
    val strokes = remember { mutableStateListOf<List<Pair<Float, Float>>>() }
    val cur = remember { mutableStateListOf<Pair<Float, Float>>() }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("서명 그리기") },
        text = {
            Box(Modifier.fillMaxWidth().height(200.dp).background(Color.White).border(1.dp, Color.Gray)) {
                Canvas(Modifier.fillMaxSize().pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { cur.clear(); cur.add(it.x to it.y) },
                        onDrag = { ch, _ -> cur.add(ch.position.x to ch.position.y) },
                        onDragEnd = { strokes.add(cur.toList()); cur.clear() },
                    )
                }) {
                    (strokes + listOf(cur.toList())).forEach { s ->
                        for (i in 1 until s.size) drawLine(Color.Black, Offset(s[i - 1].first, s[i - 1].second), Offset(s[i].first, s[i].second), strokeWidth = 7f, cap = StrokeCap.Round)
                    }
                }
                Text("여기에 서명하세요", color = Color.LightGray, modifier = Modifier.align(Alignment.BottomCenter).padding(6.dp))
            }
        },
        confirmButton = { TextButton(onClick = { onDone(strokes.toList()) }, enabled = strokes.isNotEmpty()) { Text("저장") } },
        dismissButton = { Row { TextButton(onClick = { strokes.clear() }) { Text("지우기") }; TextButton(onClick = onCancel) { Text("취소") } } },
    )
}

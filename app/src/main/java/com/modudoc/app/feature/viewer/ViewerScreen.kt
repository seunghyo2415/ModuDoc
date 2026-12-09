package com.modudoc.app.feature.viewer

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.modudoc.app.Routes
import com.modudoc.app.data.FileAccess
import com.modudoc.app.feature.convert.HtmlPdfExporter
import com.modudoc.app.feature.tts.TtsController
import com.modudoc.app.ui.components.BackTopBar
import com.modudoc.app.ui.components.BusyDialog
import com.modudoc.app.ui.components.CenterMessage
import com.modudoc.app.ui.components.MessageDialog
import com.modudoc.app.ui.components.toast
import com.modudoc.core.DocFormat
import kotlinx.coroutines.launch

@Composable
fun ViewerScreen(uri: String, nav: NavController, onBack: () -> Unit, vm: ViewerViewModel = viewModel(key = "viewer:$uri")) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(uri) { vm.start(uri) }
    val content by vm.content.collectAsState()
    val busy by vm.busy.collectAsState()
    val message by vm.message.collectAsState()
    val favorite by vm.favorite.collectAsState()
    val fallback by vm.fallbackPrint.collectAsState()
    val doc = vm.doc
    val format = doc?.format ?: DocFormat.UNKNOWN

    var menu by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var findInfo by remember { mutableStateOf("") }
    var pdfMatches by remember { mutableStateOf<List<Int>>(emptyList()) }
    var pdfMatchIdx by remember { mutableStateOf(0) }
    var showWarnings by remember { mutableStateOf(true) }
    val webHandle = remember { WebViewHandle() }
    val pdfList = rememberLazyListState()
    var tts by remember { mutableStateOf<TtsController?>(null) }
    DisposableEffect(Unit) { onDispose { tts?.shutdown() } }

    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { dest ->
        if (dest != null) vm.savePdfTo(dest)
    }

    webHandle.onFindResult = { a, t -> findInfo = if (t == 0) "결과 없음" else "$a / $t" }

    fun doSearch() {
        if (query.isBlank()) return
        when (content) {
            is ViewerContent.Web -> webHandle.find(query)
            is ViewerContent.Pdf -> scope.launch {
                val r = vm.searchPdf(query)
                if (r == null) findInfo = "PDF 검색은 Android 15 이상에서 지원"
                else {
                    pdfMatches = r; pdfMatchIdx = 0
                    findInfo = if (r.isEmpty()) "결과 없음" else "${r.size}개 페이지"
                    r.firstOrNull()?.let { pdfList.scrollToItem(it) }
                }
            }
            else -> {}
        }
    }

    Scaffold(
        topBar = {
            Column {
                BackTopBar(doc?.name ?: "문서", onBack) {
                    if (content is ViewerContent.Web || content is ViewerContent.Pdf)
                        IconButton(onClick = { searchOpen = !searchOpen; if (!searchOpen) { webHandle.clear(); findInfo = "" } }) { Icon(Icons.Default.Search, "검색") }
                    if (format.isEditable) IconButton(onClick = { nav.navigate(Routes.editor(uri)) }) { Icon(Icons.Default.Edit, "편집") }
                    IconButton(onClick = { vm.toggleFavorite() }) {
                        Icon(if (favorite) Icons.Default.Star else Icons.Default.StarBorder, "즐겨찾기", tint = if (favorite) Color(0xFFFFB300) else LocalContentColorOr())
                    }
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "더보기") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        val base = FileAccess.baseName(doc?.name ?: "문서")
                        if (content !is ViewerContent.Loading && content !is ViewerContent.Error) {
                            DropdownMenuItem(text = { Text(if (format == DocFormat.PDF) "다른 이름으로 저장" else "PDF로 저장") },
                                onClick = { menu = false; savePdf.launch("$base.pdf") })
                            DropdownMenuItem(text = { Text("PDF로 공유") }, onClick = {
                                menu = false; vm.sharePdf { f -> ctx.startActivity(FileAccess.shareIntent(ctx, f, "application/pdf")) }
                            })
                        }
                        doc?.let { d ->
                            DropdownMenuItem(text = { Text("원본 파일 공유") }, onClick = {
                                menu = false; ctx.startActivity(FileAccess.shareIntent(ctx, d.file, d.meta.mime ?: format.mime))
                            })
                        }
                        if (content is ViewerContent.Web || content is ViewerContent.Pdf) DropdownMenuItem(text = { Text("소리 내어 읽기") }, onClick = {
                            menu = false
                            scope.launch {
                                val t = tts ?: TtsController(ctx).also { tts = it }
                                val text = runCatching { vm.plainText() }.getOrDefault("")
                                if (text.isBlank()) toast(ctx, "읽을 텍스트가 없습니다. (스캔 문서는 '글자 인식'을 먼저 사용하세요)")
                                else { t.setText(text); t.play(0) }
                            }
                        })
                        if (format == DocFormat.PDF && content is ViewerContent.Pdf) {
                            DropdownMenuItem(text = { Text("주석·서명 넣기") }, onClick = { menu = false; nav.navigate(Routes.annotate(uri)) })
                            DropdownMenuItem(text = { Text("PDF 도구 (병합·분할·암호…)") }, onClick = { menu = false; nav.navigate(Routes.pdfTools(uri)) })
                            DropdownMenuItem(text = { Text("페이지를 이미지로 저장") }, onClick = { menu = false; nav.navigate(Routes.pdfToImages(uri)) })
                        }
                        if (format == DocFormat.PPTX) DropdownMenuItem(text = { Text("슬라이드를 이미지로 저장") }, onClick = {
                            menu = false
                            scope.launch {
                                runCatching { vm.buildPdf() }.onSuccess { pdf -> nav.navigate(Routes.pdfToImages(android.net.Uri.fromFile(pdf).toString())) }
                                    .onFailure { toast(ctx, it.message ?: "실패") }
                            }
                        })
                        if (format == DocFormat.PDF || format == DocFormat.IMAGE)
                            DropdownMenuItem(text = { Text("글자 인식(OCR)") }, onClick = { menu = false; nav.navigate(Routes.ocr(uri)) })
                    }
                }
                if (searchOpen) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true, modifier = Modifier.weight(1f),
                        placeholder = { Text("문서에서 찾기") }, supportingText = { if (findInfo.isNotEmpty()) Text(findInfo) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { doSearch() }),
                    )
                    IconButton(onClick = {
                        if (content is ViewerContent.Web) webHandle.next(false)
                        else if (pdfMatches.isNotEmpty()) { pdfMatchIdx = (pdfMatchIdx - 1 + pdfMatches.size) % pdfMatches.size; scope.launch { pdfList.scrollToItem(pdfMatches[pdfMatchIdx]) } }
                    }) { Icon(Icons.Default.KeyboardArrowUp, "이전") }
                    IconButton(onClick = {
                        if (content is ViewerContent.Web) { if (findInfo.isEmpty()) doSearch() else webHandle.next(true) }
                        else if (pdfMatches.isNotEmpty()) { pdfMatchIdx = (pdfMatchIdx + 1) % pdfMatches.size; scope.launch { pdfList.scrollToItem(pdfMatches[pdfMatchIdx]) } }
                        else doSearch()
                    }) { Icon(Icons.Default.KeyboardArrowDown, "다음") }
                }
            }
        },
        bottomBar = { tts?.let { TtsBar(it) { it.stop(); tts?.shutdown(); tts = null } } },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            when (val c = content) {
                ViewerContent.Loading -> CenterMessage("불러오는 중…")
                is ViewerContent.Error -> CenterMessage(c.message, MaterialTheme.colorScheme.error)
                is ViewerContent.NeedPassword -> PasswordPrompt(c.wrong, onSubmit = vm::unlock, onCancel = onBack)
                is ViewerContent.Pdf -> PdfView(c.pages, listState = pdfList)
                is ViewerContent.Image -> ZoomImage(c.file)
                is ViewerContent.Web -> {
                    if (showWarnings && c.result.warnings.isNotEmpty()) Surface(color = Color(0xFFFFF4CE)) {
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(c.result.warnings.joinToString("\n"), color = Color(0xFF5A4800), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
                            IconButton(onClick = { showWarnings = false }) { Icon(Icons.Default.Close, "닫기", tint = Color(0xFF5A4800)) }
                        }
                    }
                    DocWebView(c.htmlFile, webHandle, Modifier.fillMaxSize())
                }
            }
        }
    }
    BusyDialog(busy)
    MessageDialog("알림", message) { vm.message.value = null }
    fallback?.let { html ->
        AlertDialog(
            onDismissRequest = { vm.fallbackPrint.value = null },
            title = { Text("인쇄 화면으로 저장") },
            text = { Text("인쇄 화면이 열리면 프린터 선택에서 'PDF로 저장'을 고르세요.") },
            confirmButton = { TextButton(onClick = {
                vm.fallbackPrint.value = null
                HtmlPdfExporter.printWithSystemDialog(ctx, html, doc?.name ?: "문서", (content as? ViewerContent.Web)?.result?.pageSizeMm)
            }) { Text("인쇄 화면 열기") } },
            dismissButton = { TextButton(onClick = { vm.fallbackPrint.value = null }) { Text("취소") } },
        )
    }
}

@Composable
private fun LocalContentColorOr(): Color = MaterialTheme.colorScheme.onSurfaceVariant

@Composable
private fun PasswordPrompt(wrong: Boolean, onSubmit: (String) -> Unit, onCancel: () -> Unit) {
    var pw by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("암호로 보호된 PDF") },
        text = {
            Column {
                Text(if (wrong) "암호가 틀렸습니다. 다시 입력하세요." else "이 PDF를 열려면 암호를 입력하세요.")
                OutlinedTextField(pw, { pw = it }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { TextButton(onClick = { onSubmit(pw) }, enabled = pw.isNotEmpty()) { Text("열기") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("취소") } },
    )
}

@Composable
private fun TtsBar(tts: TtsController, onClose: () -> Unit) {
    val st by tts.state.collectAsState()
    val ctx = LocalContext.current
    LaunchedEffect(st.error) { st.error?.let { toast(ctx, it); tts.clearError() } }
    Surface(tonalElevation = 3.dp, modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (st.speaking) tts.pause() else tts.play() }) {
                Icon(if (st.speaking) Icons.Default.Pause else Icons.Default.PlayArrow, if (st.speaking) "일시정지" else "읽기")
            }
            IconButton(onClick = { tts.stop() }) { Icon(Icons.Default.Stop, "처음으로") }
            Column(Modifier.weight(1f)) {
                Text("읽기 ${if (st.total == 0) 0 else st.chunk + 1}/${st.total} · 속도 ${"%.1f".format(st.rate)}x", style = MaterialTheme.typography.labelSmall)
                Slider(value = st.rate, onValueChange = { tts.setRate(it) }, valueRange = 0.5f..2f, steps = 5)
            }
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, "닫기") }
        }
    }
}

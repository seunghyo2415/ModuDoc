package com.modudoc.app.feature.editor

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import com.modudoc.app.ui.components.freePanZoom
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.modudoc.app.Routes
import com.modudoc.app.ui.components.BackTopBar
import com.modudoc.app.ui.components.BusyDialog
import com.modudoc.app.ui.components.CenterMessage
import com.modudoc.app.ui.components.MessageDialog
import com.modudoc.core.DocFormat
import com.modudoc.core.edit.EditPara
import com.modudoc.core.xlsx.XSheet
import com.modudoc.core.xlsx.XlsxWorkbook

@Composable
fun EditorScreen(uri: String, nav: NavController, onBack: () -> Unit, vm: EditorViewModel = viewModel(key = "editor:$uri")) {
    LaunchedEffect(uri) { vm.start(uri) }
    val busy by vm.busy.collectAsState()
    val msg by vm.message.collectAsState()
    val err by vm.error.collectAsState()
    val modified by vm.modified.collectAsState()
    val saved by vm.saved.collectAsState()
    var menu by remember { mutableStateOf(false) }
    var confirmExit by remember { mutableStateOf(false) }
    val doc = vm.doc
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(doc?.format?.mime ?: "*/*")) { it?.let { d -> vm.save(d) } }

    LaunchedEffect(saved) {
        if (saved) {
            vm.saved.value = false
            nav.navigate(Routes.viewer(uri)) { popUpTo(Routes.HOME) }
        }
    }
    BackHandler(enabled = modified) { confirmExit = true }

    Scaffold(topBar = {
        BackTopBar("편집: ${doc?.name ?: ""}", { if (modified) confirmExit = true else onBack() }) {
            IconButton(onClick = { vm.save(null) }, enabled = doc != null) { Icon(Icons.Default.Save, "저장") }
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "더보기") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text("원본에 저장") }, onClick = { menu = false; vm.save(null) })
                DropdownMenuItem(text = { Text("다른 이름으로 저장") }, onClick = { menu = false; saveAs.launch(doc?.name ?: "문서") })
            }
        }
    }) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            when {
                err != null -> CenterMessage(err!!, MaterialTheme.colorScheme.error)
                vm.model is EditModel.Paragraphs -> ParagraphEditor(vm, doc!!.format)
                vm.model is EditModel.Sheet -> SheetEditor(vm)
                vm.model is EditModel.Text -> TextEditor(vm)
            }
        }
    }
    BusyDialog(busy)
    MessageDialog("편집", msg) { vm.message.value = null }
    if (confirmExit) AlertDialog(
        onDismissRequest = { confirmExit = false },
        title = { Text("저장하지 않은 변경") },
        text = { Text("변경 내용을 저장하지 않고 나갈까요?") },
        confirmButton = { TextButton(onClick = { confirmExit = false; vm.save(null) }) { Text("저장") } },
        dismissButton = { TextButton(onClick = { confirmExit = false; onBack() }) { Text("저장 안 함") } },
    )
}

// ===================== 문단 편집 (DOCX / HWP / HWPX) =====================

@Composable
private fun ParagraphEditor(vm: EditorViewModel, format: DocFormat) {
    val paras by vm.paragraphs.collectAsState()
    var editing by remember { mutableStateOf<EditPara?>(null) }
    LazyColumn(contentPadding = PaddingValues(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Text(
                "문단을 누르면 내용·서식을 고칠 수 있습니다. 표·그림이 든 문단은 원본 보존을 위해 편집할 수 없습니다." +
                    if (format == DocFormat.HWP) "\n(HWP: 줄바꿈·탭은 공백으로 저장됩니다)" else "",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(4.dp),
            )
        }
        items(paras, key = { it.index }) { p ->
            Card(
                onClick = { if (p.editable) editing = p },
                colors = CardDefaults.cardColors(containerColor = if (p.editable) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerLowest),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("#${p.index + 1}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (p.location != "본문") Text(p.location, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        p.sizePt?.let { Text("${it.toInt()}pt", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        if (!p.editable) Text(p.reason ?: "편집 불가", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                    Text(
                        p.text.ifEmpty { "(빈 문단)" }, maxLines = 5, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (p.bold) FontWeight.Bold else null, fontStyle = if (p.italic) FontStyle.Italic else null,
                        color = if (p.text.isEmpty() || !p.editable) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
    editing?.let { p ->
        ParagraphDialog(
            p, onDismiss = { editing = null },
            onApply = { t, b, i, s -> vm.updatePara(p.index, t, b, i, s); editing = null },
            onInsert = { vm.insertPara(p.index, ""); editing = null },
            onDelete = { vm.deletePara(p.index); editing = null },
        )
    }
}

private val SIZES = listOf<Float?>(null, 8f, 9f, 10f, 11f, 12f, 14f, 16f, 18f, 20f, 24f, 28f, 32f, 40f)

@Composable
private fun ParagraphDialog(p: EditPara, onDismiss: () -> Unit, onApply: (String, Boolean, Boolean, Float?) -> Unit, onInsert: () -> Unit, onDelete: () -> Unit) {
    var text by remember { mutableStateOf(p.text) }
    var bold by remember { mutableStateOf(p.bold) }
    var italic by remember { mutableStateOf(p.italic) }
    var size by remember { mutableStateOf(p.sizePt) }
    var sizeMenu by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("문단 #${p.index + 1} 편집") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 320.dp),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontWeight = if (bold) FontWeight.Bold else null, fontStyle = if (italic) FontStyle.Italic else null))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(bold, { bold = !bold }, label = { Text("굵게", fontWeight = FontWeight.Bold) })
                    FilterChip(italic, { italic = !italic }, label = { Text("기울임", fontStyle = FontStyle.Italic) })
                    Box {
                        AssistChip(onClick = { sizeMenu = true }, label = { Text(size?.let { "${formatSize(it)}pt" } ?: "크기 유지") })
                        DropdownMenu(sizeMenu, { sizeMenu = false }) {
                            SIZES.forEach { s -> DropdownMenuItem(text = { Text(s?.let { "${formatSize(it)}pt" } ?: "유지") }, onClick = { size = s ?: p.sizePt; sizeMenu = false }) }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onInsert) { Text("아래에 문단 추가") }
                    TextButton(onClick = onDelete) { Text("문단 삭제", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(text, bold, italic, size) }) { Text("적용") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}

private fun formatSize(f: Float) = if (f == f.toInt().toFloat()) f.toInt().toString() else "%.1f".format(f)

// ===================== 시트 편집 (XLSX) =====================

private data class CellPos(val r: Int, val c: Int)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SheetEditor(vm: EditorViewModel) {
    val sheet by vm.sheet.collectAsState()
    val idx by vm.sheetIndex.collectAsState()
    val names = vm.sheetNames
    val hScroll = rememberScrollState()
    var editCell by remember { mutableStateOf<CellPos?>(null) }
    var rowMenu by remember { mutableStateOf<Int?>(null) }
    var colMenu by remember { mutableStateOf<Int?>(null) }
    val s: XSheet = sheet ?: return
    val rows = (s.maxRow + 1 + 30).coerceIn(30, 3030)
    val cols = (s.maxCol + 1 + 5).coerceIn(8, 80)
    var zoom by remember { mutableFloatStateOf(1f) } // 두 손가락 확대/축소 (0.5~2.5배)
    val listState = rememberLazyListState()
    val cellW = 96.dp * zoom
    val cellH = 34.dp * zoom
    val headW = 44.dp * zoom
    val font = (13 * zoom).sp

    Column(Modifier.fillMaxSize()) {
        if (names.size > 1) PrimaryScrollableTabRow(selectedTabIndex = idx, edgePadding = 8.dp) {
            names.forEachIndexed { i, n -> Tab(selected = i == idx, onClick = { vm.selectSheet(i) }, text = { Text(n) }) }
        }
        Text("칸을 누르면 값·수식(=SUM(A1:A3) 등)을 입력합니다. 두 손가락으로 확대/축소, 한 손가락으로 대각선 이동도 됩니다. 행/열 머리글을 길게 누르면 추가·삭제할 수 있습니다. 수식 결과는 엑셀에서 열 때 다시 계산됩니다.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp))
        LazyColumn(
            Modifier.fillMaxSize().freePanZoom(
                hScroll,
                onPanY = { listState.dispatchRawDelta(it) },
                onZoom = { z, _ -> zoom = (zoom * z).coerceIn(0.5f, 2.5f) },
            ),
            state = listState,
        ) {
            stickyHeader {
                Row(Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                    HeaderCell("", headW, zoom = zoom)
                    Row(Modifier.horizontalScroll(hScroll, enabled = false)) {
                        for (c in 0 until cols) Box {
                            HeaderCell(XlsxWorkbook.colName(c), cellW, zoom = zoom, modifier = Modifier.combinedClickable(onClick = {}, onLongClick = { colMenu = c }))
                            DropdownMenu(colMenu == c, { colMenu = null }) {
                                DropdownMenuItem(text = { Text("왼쪽에 열 삽입") }, onClick = { colMenu = null; vm.insertCol(c) })
                                DropdownMenuItem(text = { Text("오른쪽에 열 삽입") }, onClick = { colMenu = null; vm.insertCol(c + 1) })
                                DropdownMenuItem(text = { Text("${XlsxWorkbook.colName(c)} 열 삭제") }, onClick = { colMenu = null; vm.deleteCol(c) })
                            }
                        }
                    }
                }
            }
            items(rows) { r ->
                Row {
                    Box {
                        HeaderCell("${r + 1}", headW, zoom = zoom, modifier = Modifier.combinedClickable(onClick = {}, onLongClick = { rowMenu = r }))
                        DropdownMenu(rowMenu == r, { rowMenu = null }) {
                            DropdownMenuItem(text = { Text("위에 행 삽입") }, onClick = { rowMenu = null; vm.insertRow(r) })
                            DropdownMenuItem(text = { Text("아래에 행 삽입") }, onClick = { rowMenu = null; vm.insertRow(r + 1) })
                            DropdownMenuItem(text = { Text("${r + 1}행 삭제") }, onClick = { rowMenu = null; vm.deleteRow(r) })
                        }
                    }
                    Row(Modifier.horizontalScroll(hScroll, enabled = false)) {
                        for (c in 0 until cols) {
                            val cell = s.cell(r, c)
                            Box(
                                Modifier.width(cellW).height(cellH).border(0.5.dp, Color(0x33888888))
                                    .background(cell?.fill?.let { runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull() } ?: Color.Transparent)
                                    .combinedClickable(onClick = { editCell = CellPos(r, c) }).padding(horizontal = 4.dp),
                                contentAlignment = if (cell?.numeric == true) Alignment.CenterEnd else Alignment.CenterStart,
                            ) {
                                if (cell != null) Text(
                                    cell.display, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = font,
                                    fontWeight = if (cell.bold) FontWeight.Bold else null, fontStyle = if (cell.italic) FontStyle.Italic else null,
                                    color = if (cell.formula != null) MaterialTheme.colorScheme.primary else Color.Unspecified,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    editCell?.let { pos ->
        var value by remember(pos) { mutableStateOf(vm.rawCell(pos.r, pos.c)) }
        AlertDialog(
            onDismissRequest = { editCell = null },
            title = { Text("${XlsxWorkbook.ref(pos.r, pos.c)} 셀") },
            text = {
                Column {
                    OutlinedTextField(value, { value = it }, modifier = Modifier.fillMaxWidth(), label = { Text("값 또는 =수식") })
                    s.cell(pos.r, pos.c)?.formula?.let { Text("현재 계산값: ${s.cell(pos.r, pos.c)?.display}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
                }
            },
            confirmButton = { TextButton(onClick = { vm.setCell(pos.r, pos.c, value); editCell = null }) { Text("확인") } },
            dismissButton = { TextButton(onClick = { editCell = null }) { Text("취소") } },
        )
    }
}

@Composable
private fun HeaderCell(text: String, w: androidx.compose.ui.unit.Dp, zoom: Float = 1f, modifier: Modifier = Modifier) {
    Box(
        modifier.width(w).height(30.dp * zoom).background(MaterialTheme.colorScheme.surfaceContainerHigh).border(0.5.dp, Color(0x55888888)),
        contentAlignment = Alignment.Center,
    ) { Text(text, fontSize = (12 * zoom).sp, maxLines = 1, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

// ===================== 텍스트 편집 (TXT) =====================

@Composable
private fun TextEditor(vm: EditorViewModel) {
    val text by vm.text.collectAsState()
    if (text.length > 1_000_000) {
        CenterMessage("파일이 너무 커서(100만 자 초과) 편집할 수 없습니다. 보기만 가능합니다.")
        return
    }
    OutlinedTextField(
        value = text, onValueChange = vm::setText, modifier = Modifier.fillMaxSize().padding(8.dp),
        textStyle = MaterialTheme.typography.bodyLarge, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
    )
}

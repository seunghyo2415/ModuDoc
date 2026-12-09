package com.modudoc.app.feature.pdftools

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.modudoc.app.data.DocumentOpener
import com.modudoc.app.data.FileAccess
import com.modudoc.app.data.OpenedDoc
import com.modudoc.app.feature.viewer.PdfPages
import com.modudoc.app.ui.components.BackTopBar
import com.modudoc.app.ui.components.Busy
import com.modudoc.app.ui.components.BusyDialog
import com.modudoc.app.ui.components.ChoiceRow
import com.modudoc.app.ui.components.MessageDialog
import com.modudoc.app.ui.components.parsePageRanges
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState
import java.io.File

enum class PdfTool(val title: String, val desc: String) {
    MERGE("병합", "여러 PDF를 하나로 합치기"),
    SPLIT("분할", "페이지마다 또는 범위별로 나누기"),
    ORGANIZE("페이지 정리", "페이지 삭제·회전·순서 변경"),
    COMPRESS("용량 줄이기", "이미지를 다시 압축해 파일 크기 줄이기"),
    ENCRYPT("암호 설정", "열 때 암호를 묻도록 보호"),
    DECRYPT("암호 해제", "알고 있는 암호로 보호 해제"),
    WATERMARK("워터마크", "모든 페이지에 글자 워터마크 넣기"),
}

data class OrgPage(val index: Int, val rotate: Int = 0, val selected: Boolean = false)

class PdfToolsViewModel(app: Application) : AndroidViewModel(app) {
    val tool = MutableStateFlow<PdfTool?>(null)
    val source = MutableStateFlow<OpenedDoc?>(null)
    val pageCount = MutableStateFlow(0)
    val mergeList = MutableStateFlow<List<OpenedDoc>>(emptyList())
    val orgPages = MutableStateFlow<List<OrgPage>>(emptyList())
    val busy = MutableStateFlow<Busy?>(null)
    val message = MutableStateFlow<String?>(null)
    var pages: PdfPages? = null
        private set
    /** 결과는 캐시에 만든 뒤 사용자가 고른 위치로 복사 */
    private var pendingResult: File? = null
    val needSaveName = MutableStateFlow<String?>(null)

    private val ctx get() = getApplication<Application>()
    private fun tmp(name: String) = File(ctx.cacheDir, "export/${System.nanoTime()}_$name").apply { parentFile?.mkdirs() }

    fun loadSource(uri: String) = viewModelScope.launch {
        busy.value = Busy("PDF를 여는 중…")
        try {
            val d = DocumentOpener.open(ctx, uri, recordRecent = false)
            source.value = d
            pages?.close(); pages = null
            pageCount.value = 0
            withContext(Dispatchers.IO) {
                runCatching { PdfPages(d.file) }.onSuccess { p -> pages = p; pageCount.value = p.count }
                    .onFailure { e -> if (e !is SecurityException) throw e }
            }
            orgPages.value = (0 until pageCount.value).map { OrgPage(it) }
        } catch (e: Throwable) { message.value = "열 수 없습니다: ${e.message}" } finally { busy.value = null }
    }

    fun addMerge(uris: List<Uri>) = viewModelScope.launch {
        busy.value = Busy("파일 준비 중…")
        try {
            val added = uris.map { DocumentOpener.open(ctx, it.toString(), recordRecent = false) }
            mergeList.value = mergeList.value + added
        } catch (e: Throwable) { message.value = e.message } finally { busy.value = null }
    }

    fun moveMerge(i: Int, d: Int) {
        val l = mergeList.value.toMutableList(); val j = i + d
        if (j in l.indices) { l.add(j, l.removeAt(i)); mergeList.value = l }
    }
    fun removeMerge(i: Int) { mergeList.value = mergeList.value.toMutableList().apply { removeAt(i) } }

    private fun run(label: String, saveName: String, block: suspend (File) -> String?) = viewModelScope.launch {
        busy.value = Busy(label, 0f)
        try {
            val out = tmp(saveName)
            val note = block(out)
            pendingResult = out
            needSaveName.value = saveName
            note?.let { message.value = it }
        } catch (e: InvalidPasswordException) {
            message.value = "암호가 걸린 PDF이거나 암호가 틀렸습니다."
        } catch (e: Throwable) {
            message.value = "실패: ${e.message ?: e.javaClass.simpleName}"
        } finally { busy.value = null }
    }

    fun saveResultTo(dest: Uri) = viewModelScope.launch {
        val f = pendingResult ?: return@launch
        needSaveName.value = null
        try { FileAccess.writeFileToUri(ctx, f, dest); message.value = (message.value?.let { "$it\n" } ?: "") + "저장했습니다." }
        catch (e: Throwable) { message.value = "저장 실패: ${e.message}" } finally { f.delete(); pendingResult = null }
    }
    fun cancelSave() { pendingResult?.delete(); pendingResult = null; needSaveName.value = null }

    private val base get() = FileAccess.baseName(source.value?.name ?: "문서")

    fun merge() {
        val list = mergeList.value
        run("병합하는 중…", "병합_${list.size}개.pdf") { out -> PdfOps.merge(list.map { it.file }, out); null }
    }

    fun organize() {
        val src = source.value ?: return
        val edits = orgPages.value.map { PdfOps.PageEdit(it.index, it.rotate) }
        if (edits.isEmpty()) { message.value = "모든 페이지를 지울 수는 없습니다."; return }
        run("페이지를 정리하는 중…", "${base}_정리.pdf") { out -> PdfOps.organize(src.file, edits, out); null }
    }

    fun compress(level: PdfOps.CompressLevel) {
        val src = source.value ?: return
        run("용량을 줄이는 중…", "${base}_압축.pdf") { out ->
            val n = PdfOps.compress(src.file, out, level) { p -> busy.value = Busy("용량을 줄이는 중…", p) }
            "이미지 ${n}개 재압축: ${FileAccess.formatSize(src.file.length())} → ${FileAccess.formatSize(out.length())}" +
                if (out.length() >= src.file.length()) "\n(이미 최적화된 파일이라 줄어들지 않았습니다)" else ""
        }
    }

    fun encrypt(pw: String, owner: String) {
        val src = source.value ?: return
        run("암호를 거는 중…", "${base}_암호.pdf") { out -> PdfOps.encrypt(src.file, out, pw, owner); null }
    }

    fun decrypt(pw: String) {
        val src = source.value ?: return
        run("암호를 해제하는 중…", "${base}_해제.pdf") { out -> PdfOps.decrypt(src.file, out, pw); null }
    }

    fun watermark(text: String, opacity: Float, diagonal: Boolean) {
        val src = source.value ?: return
        run("워터마크를 넣는 중…", "${base}_워터마크.pdf") { out ->
            PdfOps.watermark(src.file, out, text, opacity, diagonal) { p -> busy.value = Busy("워터마크를 넣는 중…", p) }; null
        }
    }

    /** 분할 결과는 여러 파일이므로 폴더에 저장 */
    fun split(tree: Uri, ranges: List<List<Int>>) = viewModelScope.launch {
        val src = source.value ?: return@launch
        busy.value = Busy("분할하는 중…", 0f)
        try {
            val dir = File(ctx.cacheDir, "export/split_${System.nanoTime()}").apply { mkdirs() }
            val files = PdfOps.split(src.file, ranges, dir, base) { p -> busy.value = Busy("분할하는 중…", p) }
            for (f in files) {
                val u = FileAccess.createInTree(ctx, tree, f.name, "application/pdf") ?: error("파일을 만들 수 없습니다")
                FileAccess.writeFileToUri(ctx, f, u)
            }
            dir.deleteRecursively()
            message.value = "${files.size}개 파일로 나눴습니다."
        } catch (e: Throwable) { message.value = "실패: ${e.message}" } finally { busy.value = null }
    }

    override fun onCleared() { pages?.close() }
}

@Composable
fun PdfToolsScreen(uri: String?, onBack: () -> Unit, vm: PdfToolsViewModel = viewModel()) {
    val tool by vm.tool.collectAsState()
    val busy by vm.busy.collectAsState()
    val msg by vm.message.collectAsState()
    val saveName by vm.needSaveName.collectAsState()
    LaunchedEffect(uri) { if (uri != null && vm.source.value == null) vm.loadSource(uri) }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { d ->
        if (d != null) vm.saveResultTo(d) else vm.cancelSave()
    }
    LaunchedEffect(saveName) { saveName?.let { saver.launch(it) } }
    BackHandler(enabled = tool != null) { vm.tool.value = null }

    Scaffold(topBar = { BackTopBar(tool?.title ?: "PDF 도구", { if (tool != null) vm.tool.value = null else onBack() }) }) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            when (tool) {
                null -> Column(Modifier.verticalScroll(rememberScrollState())) {
                    PdfTool.entries.forEach { t ->
                        ListItem(headlineContent = { Text(t.title) }, supportingContent = { Text(t.desc) },
                            modifier = Modifier.clickable { vm.tool.value = t })
                        HorizontalDivider()
                    }
                }
                PdfTool.MERGE -> MergePanel(vm)
                PdfTool.ORGANIZE -> SourceRequired(vm) { OrganizePanel(vm) }
                PdfTool.SPLIT -> SourceRequired(vm) { SplitPanel(vm) }
                PdfTool.COMPRESS -> SourceRequired(vm) { CompressPanel(vm) }
                PdfTool.ENCRYPT -> SourceRequired(vm) { EncryptPanel(vm) }
                PdfTool.DECRYPT -> SourceRequired(vm, allowEncrypted = true) { DecryptPanel(vm) }
                PdfTool.WATERMARK -> SourceRequired(vm) { WatermarkPanel(vm) }
            }
        }
    }
    BusyDialog(busy)
    MessageDialog("PDF 도구", msg) { vm.message.value = null }
}

@Composable
private fun SourceRequired(vm: PdfToolsViewModel, allowEncrypted: Boolean = false, content: @Composable () -> Unit) {
    val src by vm.source.collectAsState()
    val count by vm.pageCount.collectAsState()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { u -> vm.loadSource(u.toString()) } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(src?.let { "${it.name}" + if (count > 0) " · ${count}쪽" else " · 암호 PDF" } ?: "PDF를 선택하세요",
                modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            OutlinedButton(onClick = { pick.launch(arrayOf("application/pdf")) }) { Text(if (src == null) "PDF 선택" else "변경") }
        }
        HorizontalDivider()
        if (src != null && (count > 0 || allowEncrypted)) content()
        else if (src != null) Text("암호가 걸린 PDF입니다. 먼저 '암호 해제'를 사용하세요.", modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun MergePanel(vm: PdfToolsViewModel) {
    val list by vm.mergeList.collectAsState()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.addMerge(it) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = { pick.launch(arrayOf("application/pdf")) }) { Text("PDF 추가") }
        list.forEachIndexed { i, d ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}. ${d.name}", modifier = Modifier.weight(1f))
                    IconButton(onClick = { vm.moveMerge(i, -1) }) { Icon(Icons.Default.ArrowUpward, "위로") }
                    IconButton(onClick = { vm.moveMerge(i, 1) }) { Icon(Icons.Default.ArrowDownward, "아래로") }
                    IconButton(onClick = { vm.removeMerge(i) }) { Icon(Icons.Default.Delete, "빼기") }
                }
            }
        }
        Button(onClick = vm::merge, enabled = list.size >= 2, modifier = Modifier.fillMaxWidth()) { Text("${list.size}개 병합하여 저장") }
    }
}

@Composable
private fun SplitPanel(vm: PdfToolsViewModel) {
    val count by vm.pageCount.collectAsState()
    var eachPage by remember { mutableStateOf(true) }
    var text by remember { mutableStateOf("") }
    val ranges: List<List<Int>>? = if (eachPage) (0 until count).map { listOf(it) }
    else text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.map { parsePageRanges(it, count) ?: return@map null }.let { l -> if (l.isEmpty() || l.any { it == null }) null else l.filterNotNull() }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { t -> if (t != null && ranges != null) vm.split(t, ranges) }
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ChoiceRow("방식", listOf(true, false), eachPage, { if (it) "한 페이지씩" else "범위 지정" }) { eachPage = it }
        if (!eachPage) OutlinedTextField(text, { text = it }, label = { Text("범위 (쉼표로 파일 구분)") }, placeholder = { Text("예: 1-3, 4-7, 8-") },
            isError = text.isNotBlank() && ranges == null, modifier = Modifier.fillMaxWidth(),
            supportingText = { Text(if (ranges != null) "${ranges.size}개 파일이 만들어집니다" else "1~$count 범위로 입력") })
        Button(onClick = { folder.launch(null) }, enabled = !ranges.isNullOrEmpty(), modifier = Modifier.fillMaxWidth()) { Text("저장할 폴더 선택 후 분할") }
    }
}

@Composable
private fun OrganizePanel(vm: PdfToolsViewModel) {
    val items by vm.orgPages.collectAsState()
    val grid = rememberLazyGridState()
    val reorder = rememberReorderableLazyGridState(grid) { from, to ->
        vm.orgPages.value = vm.orgPages.value.toMutableList().apply { add(to.index, removeAt(from.index)) }
    }
    val selected = items.count { it.selected }
    fun update(f: (OrgPage) -> OrgPage?) { vm.orgPages.value = vm.orgPages.value.mapNotNull { if (it.selected) f(it) else it } }
    Column(Modifier.fillMaxSize()) {
        Text("눌러서 선택, 길게 눌러 끌면 순서 변경. 선택 ${selected}개", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp))
        Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            IconButton(onClick = { update { it.copy(rotate = it.rotate - 90) } }, enabled = selected > 0) { Icon(Icons.AutoMirrored.Filled.RotateLeft, "왼쪽 회전") }
            IconButton(onClick = { update { it.copy(rotate = it.rotate + 90) } }, enabled = selected > 0) { Icon(Icons.AutoMirrored.Filled.RotateRight, "오른쪽 회전") }
            IconButton(onClick = { update { null } }, enabled = selected > 0) { Icon(Icons.Default.Delete, "삭제") }
            Button(onClick = vm::organize, modifier = Modifier.weight(1f)) { Text("저장 (${items.size}쪽)") }
        }
        LazyVerticalGrid(GridCells.Adaptive(104.dp), state = grid, contentPadding = PaddingValues(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(items, key = { it.index }) { p ->
                ReorderableItem(reorder, key = p.index) {
                    Card(onClick = { vm.orgPages.value = vm.orgPages.value.map { if (it.index == p.index) it.copy(selected = !it.selected) else it } },
                        modifier = Modifier.longPressDraggableHandle()
                            .border(if (p.selected) 3.dp else 0.dp, if (p.selected) MaterialTheme.colorScheme.primary else Color.Transparent)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.fillMaxWidth().aspectRatio(0.72f).padding(4.dp), contentAlignment = Alignment.Center) {
                                Thumb(vm, p.index, Modifier.rotate(p.rotate.toFloat()))
                                if (p.selected) Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.align(Alignment.TopEnd))
                            }
                            Text("${p.index + 1}", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(bottom = 4.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Thumb(vm: PdfToolsViewModel, index: Int, modifier: Modifier = Modifier) {
    var bmp by remember(index) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(index) { bmp = vm.pages?.let { runCatching { it.render(index, 240) }.getOrNull() } }
    bmp?.let { Image(it.asImageBitmap(), "${index + 1}쪽", modifier) }
}

@Composable
private fun CompressPanel(vm: PdfToolsViewModel) {
    var level by remember { mutableStateOf(PdfOps.CompressLevel.NORMAL) }
    val src by vm.source.collectAsState()
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("현재 크기: ${FileAccess.formatSize(src?.file?.length() ?: 0)}")
        ChoiceRow("압축 정도", PdfOps.CompressLevel.entries, level, { it.label }) { level = it }
        Text("사진·스캔 이미지가 많은 PDF에서 효과가 큽니다. 글자만 있는 PDF는 거의 줄지 않습니다.", style = MaterialTheme.typography.bodySmall)
        Button(onClick = { vm.compress(level) }, modifier = Modifier.fillMaxWidth()) { Text("용량 줄이기") }
    }
}

@Composable
private fun EncryptPanel(vm: PdfToolsViewModel) {
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var owner by remember { mutableStateOf("") }
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PwField("열기 암호", pw) { pw = it }
        PwField("열기 암호 확인", pw2) { pw2 = it }
        PwField("권한 암호 (선택, 비우면 열기 암호와 동일)", owner) { owner = it }
        if (pw2.isNotEmpty() && pw != pw2) Text("암호가 일치하지 않습니다", color = MaterialTheme.colorScheme.error)
        Text("AES-256 방식으로 암호화합니다. 암호를 잊으면 열 수 없으니 꼭 기억하세요.", style = MaterialTheme.typography.bodySmall)
        Button(onClick = { vm.encrypt(pw, owner) }, enabled = pw.isNotEmpty() && pw == pw2, modifier = Modifier.fillMaxWidth()) { Text("암호 설정하여 저장") }
    }
}

@Composable
private fun DecryptPanel(vm: PdfToolsViewModel) {
    var pw by remember { mutableStateOf("") }
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PwField("현재 암호", pw) { pw = it }
        Text("암호를 알고 있는 PDF만 해제할 수 있습니다.", style = MaterialTheme.typography.bodySmall)
        Button(onClick = { vm.decrypt(pw) }, modifier = Modifier.fillMaxWidth()) { Text("암호 해제하여 저장") }
    }
}

@Composable
private fun PwField(label: String, v: String, on: (String) -> Unit) = OutlinedTextField(
    v, on, label = { Text(label) }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(),
)

@Composable
private fun WatermarkPanel(vm: PdfToolsViewModel) {
    var text by remember { mutableStateOf("대외비") }
    var opacity by remember { mutableStateOf(0.25f) }
    var diagonal by remember { mutableStateOf(true) }
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(text, { text = it }, label = { Text("워터마크 글자") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text("투명도 ${(opacity * 100).toInt()}%")
        Slider(opacity, { opacity = it }, valueRange = 0.05f..0.8f)
        Row(verticalAlignment = Alignment.CenterVertically) { Text("대각선으로 넣기", Modifier.weight(1f)); Switch(diagonal, { diagonal = it }) }
        Button(onClick = { vm.watermark(text, opacity, diagonal) }, enabled = text.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("워터마크 넣어 저장") }
    }
}

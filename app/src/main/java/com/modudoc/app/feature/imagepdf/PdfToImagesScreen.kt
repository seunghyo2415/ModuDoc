package com.modudoc.app.feature.imagepdf

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PdfToImagesViewModel(app: Application) : AndroidViewModel(app) {
    val doc = MutableStateFlow<OpenedDoc?>(null)
    val pageCount = MutableStateFlow(0)
    val busy = MutableStateFlow<Busy?>(null)
    val message = MutableStateFlow<String?>(null)
    private var pages: PdfPages? = null

    fun load(uri: String) = viewModelScope.launch {
        busy.value = Busy("PDF를 여는 중…")
        try {
            val d = DocumentOpener.open(getApplication(), uri, recordRecent = !uri.startsWith("file:"))
            pages?.close()
            pages = withContext(Dispatchers.IO) { PdfPages(d.file) }
            doc.value = d
            pageCount.value = pages!!.count
        } catch (e: SecurityException) {
            message.value = "암호가 걸린 PDF입니다. PDF 도구에서 암호를 먼저 해제하세요."
        } catch (e: Throwable) {
            message.value = "PDF를 열 수 없습니다: ${e.message}"
        } finally { busy.value = null }
    }

    fun export(tree: Uri, indices: List<Int>, png: Boolean, dpi: Int) = viewModelScope.launch {
        val p = pages ?: return@launch
        val base = FileAccess.baseName(doc.value?.name ?: "pdf")
        busy.value = Busy("이미지로 저장하는 중…", 0f)
        try {
            indices.forEachIndexed { k, i ->
                val bmp = p.renderForExport(i, dpi)
                val name = "${base}_${(i + 1).toString().padStart(3, '0')}.${if (png) "png" else "jpg"}"
                val uri = FileAccess.createInTree(getApplication(), tree, name, if (png) "image/png" else "image/jpeg") ?: error("파일을 만들 수 없습니다")
                FileAccess.writeToUri(getApplication(), uri) { os ->
                    bmp.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 92, os)
                }
                bmp.recycle()
                busy.value = Busy("이미지로 저장하는 중… (${k + 1}/${indices.size})", (k + 1f) / indices.size)
            }
            message.value = "${indices.size}개 이미지를 저장했습니다."
        } catch (e: Throwable) {
            message.value = "실패: ${e.message}"
        } finally { busy.value = null }
    }

    override fun onCleared() { pages?.close() }
}

@Composable
fun PdfToImagesScreen(uri: String?, onBack: () -> Unit, vm: PdfToImagesViewModel = viewModel()) {
    val doc by vm.doc.collectAsState()
    val count by vm.pageCount.collectAsState()
    val busy by vm.busy.collectAsState()
    val msg by vm.message.collectAsState()
    var range by remember { mutableStateOf("") }
    var png by remember { mutableStateOf(false) }
    var dpi by remember { mutableStateOf(150) }
    var pendingIdx by remember { mutableStateOf<List<Int>>(emptyList()) }

    LaunchedEffect(uri) { if (uri != null && vm.doc.value == null) vm.load(uri) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { u -> vm.load(u.toString()) } }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) vm.export(tree, pendingIdx, png, dpi)
    }
    val indices = if (range.isBlank()) (0 until count).toList() else parsePageRanges(range, count)

    Scaffold(topBar = { BackTopBar("PDF → 이미지", onBack) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState())) {
            Button(onClick = { pick.launch(arrayOf("application/pdf")) }, modifier = Modifier.padding(16.dp)) { Text(if (doc == null) "PDF 선택" else "다른 PDF 선택") }
            doc?.let { d ->
                Text("${d.name} · ${count}페이지", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 16.dp))
                OutlinedTextField(
                    range, { range = it }, label = { Text("페이지 범위 (비우면 전체)") }, placeholder = { Text("예: 1-3, 5, 8-") },
                    isError = indices == null, singleLine = true,
                    supportingText = { Text(if (indices == null) "범위를 확인하세요 (1~$count)" else "${indices.size}개 페이지") },
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                )
                ChoiceRow("형식", listOf(false, true), png, { if (it) "PNG (무손실)" else "JPG (작은 용량)" }) { png = it }
                ChoiceRow("해상도", listOf(72, 150, 300), dpi, { "$it DPI" + when (it) { 72 -> " (화면용)"; 150 -> " (보통)"; else -> " (인쇄용)" } }) { dpi = it }
                Button(
                    onClick = { pendingIdx = indices ?: emptyList(); folder.launch(null) }, enabled = !indices.isNullOrEmpty(),
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                ) { Text("저장할 폴더 선택 후 변환") }
            }
        }
    }
    BusyDialog(busy)
    MessageDialog("PDF → 이미지", msg) { vm.message.value = null }
}

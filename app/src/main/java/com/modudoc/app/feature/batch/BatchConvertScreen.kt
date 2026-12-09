package com.modudoc.app.feature.batch

import android.app.Application
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.modudoc.app.Incoming
import com.modudoc.app.data.DocumentOpener
import com.modudoc.app.data.FileAccess
import com.modudoc.app.feature.convert.HtmlPdfExporter
import com.modudoc.app.feature.home.FormatBadge
import com.modudoc.app.feature.imagepdf.ImagePdfMaker
import com.modudoc.core.DocFormat
import com.modudoc.core.DocumentConverter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class BatchItem(val uri: Uri, val name: String, val format: DocFormat, val status: String = "대기", val ok: Boolean? = null)

class BatchViewModel(app: Application) : AndroidViewModel(app) {
    val items = MutableStateFlow<List<BatchItem>>(emptyList())
    val running = MutableStateFlow(false)
    val progress = MutableStateFlow(0f)
    private var job: Job? = null
    private val ctx get() = getApplication<Application>()

    fun add(uris: List<Uri>) {
        val existing = items.value.map { it.uri }.toSet()
        items.value = items.value + uris.filter { it !in existing }.map {
            val m = FileAccess.meta(ctx, it)
            BatchItem(it, m.name, FileAccess.detectFormat(m, null))
        }
    }

    fun clear() { if (!running.value) items.value = emptyList() }

    private fun set(i: Int, status: String, ok: Boolean?) {
        items.value = items.value.toMutableList().also { it[i] = it[i].copy(status = status, ok = ok) }
    }

    fun start(tree: Uri) {
        job = viewModelScope.launch {
            running.value = true
            val list = items.value
            list.forEachIndexed { i, item ->
                set(i, "변환 중…", null)
                try {
                    val d = DocumentOpener.open(ctx, item.uri.toString(), recordRecent = false)
                    val out = File(ctx.cacheDir, "export/batch_${System.nanoTime()}.pdf").apply { parentFile?.mkdirs() }
                    when {
                        d.format == DocFormat.PDF -> d.file.copyTo(out, overwrite = true)
                        d.format == DocFormat.IMAGE -> ImagePdfMaker.make(ctx, listOf(Uri.fromFile(d.file)), out, ImagePdfMaker.Options()) {}
                        d.format.isHtmlRendered -> {
                            val dir = File(ctx.cacheDir, "html/batch_${System.nanoTime()}").apply { mkdirs() }
                            val r = withContext(Dispatchers.Default) { DocumentConverter.toHtml(d.file, d.format, d.name, dir) }
                            val html = File(dir, "index.html").apply { writeText(r.html) }
                            HtmlPdfExporter.export(ctx, html, out, r.pageSizeMm)
                            dir.deleteRecursively()
                        }
                        else -> error("지원하지 않는 형식")
                    }
                    val dest = FileAccess.createInTree(ctx, tree, FileAccess.baseName(d.name) + ".pdf", "application/pdf") ?: error("저장 파일을 만들 수 없음")
                    FileAccess.writeFileToUri(ctx, out, dest)
                    out.delete()
                    set(i, "완료", true)
                } catch (e: Throwable) {
                    set(i, "실패: ${e.message ?: e.javaClass.simpleName}", false)
                }
                progress.value = (i + 1f) / list.size
            }
            running.value = false
        }
    }

    fun cancel() { job?.cancel(); running.value = false }
}

@Composable
fun BatchConvertScreen(onBack: () -> Unit, vm: BatchViewModel = viewModel()) {
    val items by vm.items.collectAsState()
    val running by vm.running.collectAsState()
    val progress by vm.progress.collectAsState()
    LaunchedEffect(Unit) { (Incoming.pending.value as? Incoming.Many)?.let { vm.add(it.uris); Incoming.pending.value = null } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.add(it) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(vm::start) }
    val done = items.count { it.ok == true }; val failed = items.count { it.ok == false }

    Scaffold(topBar = { com.modudoc.app.ui.components.BackTopBar("일괄 PDF 변환", onBack) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("여러 문서(HWP, HWPX, DOCX, XLSX, PPTX, TXT, 이미지)를 한 번에 PDF로 바꿔 선택한 폴더에 저장합니다.", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pick.launch(arrayOf("*/*")) }, enabled = !running) { Text("파일 추가") }
                OutlinedButton(onClick = vm::clear, enabled = !running && items.isNotEmpty()) { Text("모두 빼기") }
            }
            if (running || progress > 0f) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                Text("완료 $done · 실패 $failed / 전체 ${items.size}", style = MaterialTheme.typography.labelMedium)
            }
            LazyColumn(Modifier.weight(1f)) {
                itemsIndexed(items) { _, it ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        FormatBadge(it.format)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(it.name, maxLines = 1)
                            Text(it.status, style = MaterialTheme.typography.bodySmall,
                                color = when (it.ok) { true -> Color(0xFF2E7D32); false -> MaterialTheme.colorScheme.error; null -> MaterialTheme.colorScheme.onSurfaceVariant })
                        }
                    }
                }
            }
            if (running) OutlinedButton(onClick = vm::cancel, modifier = Modifier.fillMaxWidth()) { Text("중지") }
            else Button(onClick = { folder.launch(null) }, enabled = items.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("저장 폴더 선택 후 변환 시작") }
        }
    }
}

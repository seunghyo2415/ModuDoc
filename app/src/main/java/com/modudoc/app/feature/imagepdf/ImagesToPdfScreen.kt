package com.modudoc.app.feature.imagepdf

import android.app.Application
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.modudoc.app.Incoming
import com.modudoc.app.data.FileAccess
import com.modudoc.app.ui.components.BackTopBar
import com.modudoc.app.ui.components.Busy
import com.modudoc.app.ui.components.BusyDialog
import com.modudoc.app.ui.components.ChoiceRow
import com.modudoc.app.ui.components.MessageDialog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import java.io.File

class ImagesToPdfViewModel(app: Application) : AndroidViewModel(app) {
    val images = MutableStateFlow<List<Uri>>(emptyList())
    val options = MutableStateFlow(ImagePdfMaker.Options())
    val busy = MutableStateFlow<Busy?>(null)
    val message = MutableStateFlow<String?>(null)

    fun add(uris: List<Uri>) { images.value = images.value + uris.filter { it !in images.value } }
    fun remove(uri: Uri) { images.value = images.value - uri }
    fun move(from: Int, to: Int) { images.value = images.value.toMutableList().apply { add(to, removeAt(from)) } }

    fun create(dest: Uri) = viewModelScope.launch {
        val list = images.value
        busy.value = Busy("PDF를 만드는 중…", 0f)
        try {
            val tmp = File(getApplication<Application>().cacheDir, "export/images_${System.currentTimeMillis()}.pdf").apply { parentFile?.mkdirs() }
            ImagePdfMaker.make(getApplication(), list, tmp, options.value) { p -> busy.value = Busy("PDF를 만드는 중… (${(p * list.size).toInt()}/${list.size})", p) }
            FileAccess.writeFileToUri(getApplication(), tmp, dest)
            tmp.delete()
            message.value = "${list.size}장의 이미지로 PDF를 만들었습니다."
        } catch (e: Throwable) {
            message.value = "실패: ${e.message}"
        } finally { busy.value = null }
    }
}

@Composable
fun ImagesToPdfScreen(onBack: () -> Unit, vm: ImagesToPdfViewModel = viewModel()) {
    val ctx = LocalContext.current
    val images by vm.images.collectAsState()
    val opt by vm.options.collectAsState()
    val busy by vm.busy.collectAsState()
    val msg by vm.message.collectAsState()

    LaunchedEffect(Unit) {
        (Incoming.pending.value as? Incoming.Images)?.let { vm.add(it.uris); Incoming.pending.value = null }
    }
    val pickPhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(200)) { vm.add(it) }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.add(it) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { it?.let(vm::create) }

    val listState = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(listState) { from, to -> vm.move(from.index, to.index) }

    Scaffold(topBar = { BackTopBar("이미지 → PDF", onBack) }, bottomBar = {
        Button(
            onClick = { save.launch("이미지_${System.currentTimeMillis() / 1000}.pdf") }, enabled = images.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        ) { Text("PDF 만들기 (${images.size}장)") }
    }) { pad ->
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize().padding(pad)) {
            item(key = "header") {
                Column {
                    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("사진 추가") }
                        OutlinedButton(onClick = { pickFiles.launch(arrayOf("image/*")) }) { Text("파일에서 추가") }
                    }
                    ChoiceRow("용지 크기", ImagePdfMaker.PageSize.entries, opt.pageSize, { it.label }) { vm.options.value = opt.copy(pageSize = it) }
                    if (opt.pageSize != ImagePdfMaker.PageSize.FIT)
                        ChoiceRow("방향", ImagePdfMaker.Orientation.entries, opt.orientation, { it.label }) { vm.options.value = opt.copy(orientation = it) }
                    ChoiceRow("여백", ImagePdfMaker.Margin.entries, opt.margin, { it.label }) { vm.options.value = opt.copy(margin = it) }
                    ChoiceRow("화질", listOf(0.6f, 0.85f, 0.95f), opt.quality, { when (it) { 0.6f -> "작은 용량"; 0.85f -> "보통"; else -> "고화질" } }) { vm.options.value = opt.copy(quality = it) }
                    Text(
                        if (images.isEmpty()) "이미지를 추가하세요." else "손잡이(≡)를 길게 눌러 끌면 순서를 바꿀 수 있습니다.",
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp),
                    )
                }
            }
            itemsIndexed(images, key = { _, u -> u.toString() }) { i, uri ->
                ReorderableItem(reorder, key = uri.toString()) { dragging ->
                    Card(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        elevation = CardDefaults.cardElevation(if (dragging) 8.dp else 1.dp),
                    ) {
                        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${i + 1}", modifier = Modifier.width(28.dp), style = MaterialTheme.typography.titleMedium)
                            AsyncImage(model = uri, contentDescription = null, contentScale = ContentScale.Crop,
                                modifier = Modifier.size(64.dp).clip(RoundedCornerShape(6.dp)))
                            Spacer(Modifier.width(12.dp))
                            Text(FileAccess.meta(ctx, uri).name, modifier = Modifier.weight(1f), maxLines = 2, style = MaterialTheme.typography.bodyMedium)
                            IconButton(onClick = { vm.remove(uri) }) { Icon(Icons.Default.Delete, "삭제") }
                            Icon(Icons.Default.DragHandle, "순서 변경", modifier = Modifier.draggableHandle().padding(8.dp))
                        }
                    }
                }
            }
        }
    }
    BusyDialog(busy)
    MessageDialog("이미지 → PDF", msg) { vm.message.value = null }
}

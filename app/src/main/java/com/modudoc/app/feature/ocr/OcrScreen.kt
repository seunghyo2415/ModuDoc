package com.modudoc.app.feature.ocr

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.modudoc.app.data.DocumentOpener
import com.modudoc.app.data.FileAccess
import com.modudoc.app.feature.viewer.PdfPages
import com.modudoc.app.ui.components.BackTopBar
import com.modudoc.app.ui.components.Busy
import com.modudoc.app.ui.components.BusyDialog
import com.modudoc.app.ui.components.MessageDialog
import com.modudoc.app.ui.components.toast
import com.modudoc.core.DocFormat
import com.modudoc.core.docx.DocxWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { c ->
    addOnSuccessListener { c.resume(it) }
    addOnFailureListener { c.resumeWithException(it) }
}

/**
 * 온디바이스 OCR (ML Kit 한국어 텍스트 인식 — 모델이 앱에 포함되어 인터넷 없이 동작). 한글·영문 인식.
 */
class OcrViewModel(app: Application) : AndroidViewModel(app) {
    val text = MutableStateFlow("")
    val sourceName = MutableStateFlow<String?>(null)
    val busy = MutableStateFlow<Busy?>(null)
    val message = MutableStateFlow<String?>(null)
    private val recognizer by lazy { TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build()) }

    fun recognize(uriStr: String) = viewModelScope.launch {
        busy.value = Busy("글자를 인식하는 중…", 0f)
        try {
            val d = DocumentOpener.open(getApplication(), uriStr, recordRecent = false)
            sourceName.value = d.name
            val sb = StringBuilder()
            when (d.format) {
                DocFormat.PDF -> {
                    val pages = withContext(Dispatchers.IO) { PdfPages(d.file) }
                    try {
                        for (i in 0 until pages.count) {
                            val bmp = pages.renderForExport(i, 200, 2600)
                            val r = recognizer.process(InputImage.fromBitmap(bmp, 0)).awaitResult()
                            bmp.recycle()
                            if (pages.count > 1) sb.append("── ${i + 1}쪽 ──\n")
                            sb.append(r.text).append("\n\n")
                            busy.value = Busy("글자를 인식하는 중… (${i + 1}/${pages.count})", (i + 1f) / pages.count)
                        }
                    } finally { pages.close() }
                }
                DocFormat.IMAGE -> {
                    val img = InputImage.fromFilePath(getApplication(), Uri.fromFile(d.file))
                    sb.append(recognizer.process(img).awaitResult().text)
                }
                else -> error("이미지 또는 PDF만 인식할 수 있습니다")
            }
            text.value = sb.toString().trim()
            if (text.value.isEmpty()) message.value = "인식된 글자가 없습니다."
        } catch (e: SecurityException) {
            message.value = "암호가 걸린 PDF입니다. 먼저 암호를 해제하세요."
        } catch (e: Throwable) {
            message.value = "인식 실패: ${e.message}"
        } finally { busy.value = null }
    }

    fun saveTxt(dest: Uri) = viewModelScope.launch {
        runCatching { FileAccess.writeToUri(getApplication(), dest) { it.write(text.value.toByteArray()) } }
            .onSuccess { message.value = "TXT로 저장했습니다." }.onFailure { message.value = "저장 실패: ${it.message}" }
    }

    fun saveDocx(dest: Uri) = viewModelScope.launch {
        runCatching { FileAccess.writeToUri(getApplication(), dest) { DocxWriter.writePlainText(text.value, it) } }
            .onSuccess { message.value = "DOCX로 저장했습니다." }.onFailure { message.value = "저장 실패: ${it.message}" }
    }

    override fun onCleared() { runCatching { recognizer.close() } }
}

@Composable
fun OcrScreen(uri: String?, onBack: () -> Unit, vm: OcrViewModel = viewModel()) {
    val ctx = LocalContext.current
    val text by vm.text.collectAsState()
    val src by vm.sourceName.collectAsState()
    val busy by vm.busy.collectAsState()
    val msg by vm.message.collectAsState()
    LaunchedEffect(uri) { if (uri != null && vm.sourceName.value == null) vm.recognize(uri) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { u -> vm.recognize(u.toString()) } }
    val base = FileAccess.baseName(src ?: "인식결과")
    val saveTxt = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { it?.let(vm::saveTxt) }
    val saveDocx = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(DocFormat.DOCX.mime)) { it?.let(vm::saveDocx) }

    Scaffold(topBar = { BackTopBar("글자 인식 (OCR)", onBack) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("사진이나 스캔한 PDF에서 한글·영문 글자를 추출합니다. 모든 처리는 휴대폰 안에서 이루어집니다.", style = MaterialTheme.typography.bodySmall)
            Button(onClick = { pick.launch(arrayOf("image/*", "application/pdf")) }, modifier = Modifier.fillMaxWidth()) { Text(if (src == null) "이미지/PDF 선택" else "다른 파일 선택") }
            src?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
            if (text.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = {
                        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("OCR", text))
                        toast(ctx, "복사했습니다.")
                    }) { Text("복사") }
                    OutlinedButton(onClick = { saveTxt.launch("$base.txt") }) { Text("TXT 저장") }
                    OutlinedButton(onClick = { saveDocx.launch("$base.docx") }) { Text("DOCX 저장") }
                }
            }
            OutlinedTextField(text, { vm.text.value = it }, modifier = Modifier.fillMaxWidth().weight(1f), label = { Text("인식 결과 (수정 가능)") })
        }
    }
    BusyDialog(busy)
    MessageDialog("글자 인식", msg) { vm.message.value = null }
}

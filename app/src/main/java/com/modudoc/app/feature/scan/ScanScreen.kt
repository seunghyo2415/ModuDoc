package com.modudoc.app.feature.scan

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.modudoc.app.Routes
import com.modudoc.app.data.FileAccess
import com.modudoc.app.ui.components.BackTopBar
import com.modudoc.app.ui.components.MessageDialog
import com.modudoc.app.ui.components.toast
import kotlinx.coroutines.launch

/**
 * 카메라 문서 스캔 — ML Kit Document Scanner (자동 테두리 감지·원근 보정·필터).
 * 스캐너 화면은 Google Play 서비스가 제공하므로 앱에 카메라 권한이 필요 없다.
 */
@Composable
fun ScanScreen(nav: NavController, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val activity = LocalActivity.current as Activity
    val scope = rememberCoroutineScope()
    var pdfUri by rememberSaveable { mutableStateOf<String?>(null) }
    var pages by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    val scanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val r = GmsDocumentScanningResult.fromActivityResultIntent(res.data)
            pdfUri = r?.pdf?.uri?.toString()
            pages = r?.pages?.map { it.imageUri.toString() } ?: emptyList()
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { dest ->
        val src = pdfUri
        if (dest != null && src != null) scope.launch {
            runCatching {
                FileAccess.writeToUri(ctx, dest) { os -> ctx.contentResolver.openInputStream(Uri.parse(src))!!.use { it.copyTo(os) } }
            }.onSuccess { toast(ctx, "스캔 PDF를 저장했습니다.") }.onFailure { error = "저장 실패: ${it.message}" }
        }
    }

    fun startScan() {
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(100)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG, GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        GmsDocumentScanning.getClient(options).getStartScanIntent(activity)
            .addOnSuccessListener { sender -> scanLauncher.launch(IntentSenderRequest.Builder(sender).build()) }
            .addOnFailureListener { e ->
                error = "문서 스캐너를 시작할 수 없습니다.\n(Google Play 서비스가 없거나 스캐너 모듈을 받지 못한 기기)\n\n대신 '사진으로 PDF 만들기'를 사용해 주세요.\n\n${e.message ?: ""}"
            }
    }

    Scaffold(topBar = { BackTopBar("문서 스캔", onBack) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("카메라로 문서를 찍으면 테두리를 자동으로 찾아 반듯하게 펴 줍니다. 여러 장을 연속으로 찍어 하나의 PDF로 만들 수 있습니다.",
                style = MaterialTheme.typography.bodyMedium)
            Button(onClick = ::startScan, modifier = Modifier.fillMaxWidth()) { Text(if (pdfUri == null) "스캔 시작" else "다시 스캔") }
            OutlinedButton(onClick = { nav.navigate(Routes.IMAGES_TO_PDF) }, modifier = Modifier.fillMaxWidth()) { Text("사진으로 PDF 만들기 (스캐너 없이)") }
            if (pdfUri != null) {
                Text("${pages.size}쪽 스캔됨", style = MaterialTheme.typography.titleSmall)
                Button(onClick = { save.launch("스캔_${System.currentTimeMillis() / 1000}.pdf") }, modifier = Modifier.fillMaxWidth()) { Text("PDF로 저장") }
                OutlinedButton(onClick = { nav.navigate(Routes.ocr(pdfUri)) }, modifier = Modifier.fillMaxWidth()) { Text("글자 인식(OCR)") }
                LazyVerticalGrid(GridCells.Adaptive(100.dp), contentPadding = PaddingValues(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(pages) { p -> AsyncImage(p, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(0.75f)) }
                }
            }
        }
    }
    MessageDialog("문서 스캔", error) { error = null }
}

package com.modudoc.app.feature.home

import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesomeMotion
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Transform
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.modudoc.app.Routes
import com.modudoc.app.data.FileAccess
import com.modudoc.app.data.RecentFile
import com.modudoc.app.ui.theme.formatColor
import com.modudoc.core.DocFormat

private data class Tool(val title: String, val icon: ImageVector, val route: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(nav: NavController, vm: HomeViewModel = viewModel()) {
    val ctx = LocalContext.current
    val updates: com.modudoc.app.feature.update.UpdateViewModel = viewModel()
    androidx.compose.runtime.LaunchedEffect(Unit) { updates.autoCheck() }
    // "설치 허용" 설정 화면에서 돌아오면 이어서 설치
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) updates.resumeInstall() }
        lifecycle.lifecycle.addObserver(obs)
        onDispose { lifecycle.lifecycle.removeObserver(obs) }
    }
    val files by vm.files.collectAsState()
    val filter by vm.filter.collectAsState()
    val query by vm.query.collectAsState()
    var searching by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            FileAccess.takePersistable(ctx, uri)
            nav.navigate(Routes.viewer(uri.toString()))
        }
    }

    val tools = listOf(
        Tool("이미지→PDF", Icons.Default.Image, Routes.IMAGES_TO_PDF),
        Tool("PDF→이미지", Icons.Default.PictureAsPdf, Routes.pdfToImages()),
        Tool("PDF 도구", Icons.Default.AutoAwesomeMotion, Routes.pdfTools()),
        Tool("문서 스캔", Icons.Default.DocumentScanner, Routes.SCAN),
        Tool("글자 인식", Icons.Default.TextFields, Routes.ocr()),
        Tool("일괄 PDF 변환", Icons.Default.Transform, Routes.BATCH),
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (searching) OutlinedTextField(
                        value = query, onValueChange = { vm.query.value = it }, singleLine = true,
                        placeholder = { Text("파일 이름 검색") }, modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
                    ) else Text("모두문서", fontWeight = FontWeight.Bold)
                },
                actions = {
                    IconButton(onClick = { searching = !searching; if (!searching) vm.query.value = "" }) {
                        Icon(if (searching) Icons.Default.Close else Icons.Default.Search, contentDescription = "검색")
                    }
                    IconButton(onClick = { showAbout = true }) { Icon(Icons.Default.Info, contentDescription = "앱 정보") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { openLauncher.launch(arrayOf("*/*")) },
                icon = { Icon(Icons.Default.FolderOpen, null) }, text = { Text("파일 열기") },
            )
        },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                com.modudoc.app.feature.update.UpdateBanner(updates)
                // 업무용: 각인 사진 → 이름 바꾸기 → USB 이동
                androidx.compose.material3.Card(
                    onClick = { nav.navigate(Routes.LABEL_PHOTO) },
                    colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    androidx.compose.foundation.layout.Row(Modifier.padding(14.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Icon(Icons.Default.CameraAlt, null, modifier = Modifier.padding(end = 12.dp))
                        androidx.compose.foundation.layout.Column {
                            Text("각인 사진 정리", fontWeight = FontWeight.Bold)
                            Text("사진 촬영 → 각인 문자 인식 → 이름+날짜로 USB에 저장", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Text("도구", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 6.dp))
                ToolGrid(tools) { nav.navigate(it.route) }
            }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 10.dp)) {
                    items(HomeFilter.entries) { f ->
                        FilterChip(selected = filter == f, onClick = { vm.filter.value = f }, label = { Text(f.label) })
                    }
                }
            }
            item {
                Text(
                    if (filter == HomeFilter.FAVORITE) "즐겨찾기" else "최근 파일",
                    style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp),
                )
            }
            if (files.isEmpty()) item {
                Text(
                    if (query.isNotBlank()) "검색 결과가 없습니다." else "아직 연 파일이 없습니다.\n아래 '파일 열기' 버튼이나 다른 앱의 '다른 앱으로 열기'로 문서를 열어 보세요.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp),
                )
            }
            items(files, key = { it.uri }) { f ->
                RecentRow(f, onOpen = { nav.navigate(Routes.viewer(f.uri)) }, onStar = { vm.toggleFavorite(f) }, onRemove = { vm.remove(f) })
            }
        }
    }

    if (showAbout) AlertDialog(
        onDismissRequest = { showAbout = false },
        title = { Text("모두문서 정보") },
        text = {
            Text(
                "• 광고·결제·횟수 제한 없는 무료 문서 앱입니다.\n" +
                    "• 모든 변환·편집·글자 인식은 휴대폰 안에서만 처리되며, 파일을 서버로 보내지 않습니다.\n" +
                    "• 인터넷은 앱 새 버전 확인·받기에만 사용합니다.\n" +
                    "• 최근 파일·즐겨찾기 기록은 이 기기에만 저장됩니다.\n" +
                    "• 문서 스캔 기능은 Google Play 서비스의 스캐너 화면을 사용합니다.\n\n" +
                    "사용한 오픈소스 라이선스는 README 를 참고하세요.\n\n" +
                    "현재 버전: ${com.modudoc.app.data.AppUpdater.currentName}"
            )
        },
        confirmButton = { TextButton(onClick = { showAbout = false }) { Text("닫기") } },
        dismissButton = {
            Row {
                TextButton(onClick = { showAbout = false; updates.manualCheck() }) { Text("업데이트 확인") }
                TextButton(onClick = { vm.clearHistory(); showAbout = false }) { Text("기록 지우기") }
            }
        },
    )
    com.modudoc.app.feature.update.UpdateDialogs(updates)
}

@Composable
private fun ToolGrid(tools: List<Tool>, onClick: (Tool) -> Unit) {
    Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tools.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { t ->
                    ElevatedCard(onClick = { onClick(t) }, modifier = Modifier.weight(1f)) {
                        Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(t.icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                            Spacer(Modifier.height(6.dp))
                            Text(t.title, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        }
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
fun FormatBadge(format: DocFormat, modifier: Modifier = Modifier) {
    val label = when (format) {
        DocFormat.HWP -> "HWP"; DocFormat.HWPX -> "HWPX"; DocFormat.DOCX -> "DOC"; DocFormat.XLSX -> "XLS"
        DocFormat.PPTX -> "PPT"; DocFormat.PDF -> "PDF"; DocFormat.IMAGE -> "IMG"; DocFormat.TXT -> "TXT"; else -> "?"
    }
    Box(
        modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(formatColor(format)),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun RecentRow(f: RecentFile, onOpen: () -> Unit, onStar: () -> Unit, onRemove: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FormatBadge(f.format)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Text(
                listOf(DateUtils.getRelativeTimeSpanString(f.openedAt).toString(), FileAccess.formatSize(f.size)).filter { it.isNotEmpty() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onStar) {
            Icon(if (f.favorite) Icons.Default.Star else Icons.Default.StarBorder, contentDescription = "즐겨찾기",
                tint = if (f.favorite) Color(0xFFFFB300) else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = "더보기") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("목록에서 제거") }, onClick = { menu = false; onRemove() })
            }
        }
    }
}

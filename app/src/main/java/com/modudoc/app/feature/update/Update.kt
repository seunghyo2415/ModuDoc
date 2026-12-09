package com.modudoc.app.feature.update

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.modudoc.app.data.AppUpdater
import com.modudoc.app.ui.components.Busy
import com.modudoc.app.ui.components.BusyDialog
import com.modudoc.app.ui.components.MessageDialog
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.File

/** 앱 새 버전 확인 → 받기 → 설치 */
class UpdateViewModel(app: Application) : AndroidViewModel(app) {
    val available = MutableStateFlow<AppUpdater.Update?>(null)
    val busy = MutableStateFlow<Busy?>(null)
    val message = MutableStateFlow<String?>(null)
    val needAllow = MutableStateFlow(false)
    private var downloaded: File? = null
    private var job: Job? = null

    companion object { @Volatile private var checkedThisRun = false }

    /** 앱을 켤 때 한 번 조용히 확인 (인터넷이 없으면 아무것도 안 함) */
    fun autoCheck() {
        if (checkedThisRun) return
        checkedThisRun = true
        viewModelScope.launch { available.value = runCatching { AppUpdater.check() }.getOrNull() }
    }

    /** "업데이트 확인" 버튼 */
    fun manualCheck() = viewModelScope.launch {
        busy.value = Busy("새 버전 확인 중…")
        runCatching { AppUpdater.check() }
            .onSuccess { u ->
                available.value = u
                if (u == null) message.value = "최신 버전입니다. (현재 ${AppUpdater.currentName})"
            }
            .onFailure { message.value = "확인하지 못했습니다. 인터넷 연결을 확인하세요." }
        busy.value = null
    }

    /** "업데이트" 버튼: 받기 → 확인 → 설치 화면 */
    fun update() {
        val u = available.value ?: return
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            val ctx = getApplication<Application>()
            val file = downloaded?.takeIf { it.exists() } ?: try {
                busy.value = Busy("새 버전 받는 중…", 0f)
                AppUpdater.download(ctx, u) { p -> busy.value = Busy("새 버전 받는 중…", p) }.also { downloaded = it }
            } catch (e: Throwable) {
                message.value = "받지 못했습니다: ${e.message ?: "인터넷 연결을 확인하세요"}"
                return@launch
            } finally { busy.value = null }
            install(file)
        }
    }

    private fun install(file: File) {
        val ctx = getApplication<Application>()
        if (!AppUpdater.canInstall(ctx)) { needAllow.value = true; return }
        runCatching { ctx.startActivity(AppUpdater.installIntent(ctx, file)) }
            .onFailure { message.value = "설치 화면을 열지 못했습니다: ${it.message}" }
    }

    /** 허용 설정 후 돌아왔을 때 이어서 설치 */
    fun resumeInstall() {
        val f = downloaded ?: return
        if (AppUpdater.canInstall(getApplication())) install(f)
    }
}

/** 홈 화면 맨 위 "새 버전이 있어요" 카드 */
@Composable
fun UpdateBanner(vm: UpdateViewModel) {
    val u by vm.available.collectAsState()
    val update = u ?: return
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.SystemUpdate, null, modifier = Modifier.padding(end = 12.dp))
            Column(Modifier.weight(1f)) {
                Text("업데이트가 있어요", fontWeight = FontWeight.Bold)
                Text("${update.versionName} (지금 ${AppUpdater.currentName})", style = MaterialTheme.typography.bodySmall)
                if (update.notes.isNotBlank()) Text(update.notes.lines().take(3).joinToString("\n"), style = MaterialTheme.typography.bodySmall, maxLines = 3)
            }
            Button(onClick = vm::update) { Text("업데이트") }
        }
    }
}

/** 진행률·안내 대화상자 (홈 화면에 한 번 배치) */
@Composable
fun UpdateDialogs(vm: UpdateViewModel) {
    val ctx = LocalContext.current
    val busy by vm.busy.collectAsState()
    val msg by vm.message.collectAsState()
    val needAllow by vm.needAllow.collectAsState()
    BusyDialog(busy)
    MessageDialog("업데이트", msg) { vm.message.value = null }
    if (needAllow) AlertDialog(
        onDismissRequest = { vm.needAllow.value = false },
        title = { Text("설치 허용이 필요해요 (처음 한 번만)") },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("새 버전을 설치하려면 '모두문서'에 앱 설치를 허용해야 합니다.")
                Text("1. 아래 [설정 열기]를 누릅니다\n2. '이 출처 허용'(또는 '출처를 알 수 없는 앱 설치')을 켭니다\n3. 뒤로 돌아오면 설치 화면이 바로 열립니다")
            }
        },
        confirmButton = {
            TextButton(onClick = {
                vm.needAllow.value = false
                runCatching { ctx.startActivity(AppUpdater.allowInstallIntent(ctx)) }
            }) { Text("설정 열기") }
        },
        dismissButton = { TextButton(onClick = { vm.needAllow.value = false }) { Text("나중에") } },
    )
}

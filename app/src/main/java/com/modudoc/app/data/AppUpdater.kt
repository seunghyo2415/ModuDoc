package com.modudoc.app.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.modudoc.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 앱 새 버전 확인·받기·설치.
 * - GitHub 저장소 Releases 의 "최신 릴리스"를 확인한다. 태그 이름 = "v{versionCode}" (예: v3), 첨부 파일 = APK.
 * - 서버로 보내는 것은 일반 요청(어떤 저장소의 최신 버전인지)뿐이며, 문서·사진·개인 정보는 보내지 않는다.
 * - 받은 APK 는 같은 앱 + 같은 서명 + 더 높은 버전인지 확인한 뒤에만 설치 화면을 연다.
 */
object AppUpdater {
    const val REPO = "seunghyo2415/ModuDoc"
    private const val LATEST = "https://api.github.com/repos/$REPO/releases/latest"
    const val RELEASES_PAGE = "https://github.com/$REPO/releases/latest"

    data class Update(val versionCode: Int, val versionName: String, val notes: String, val apkUrl: String, val size: Long)

    val currentCode: Int get() = BuildConfig.VERSION_CODE
    val currentName: String get() = BuildConfig.VERSION_NAME

    /** 새 버전이 있으면 정보, 없으면 null. 인터넷이 없거나 실패하면 예외 */
    suspend fun check(): Update? = withContext(Dispatchers.IO) {
        val conn = (URL(LATEST).openConnection() as HttpURLConnection).apply {
            connectTimeout = 6000; readTimeout = 8000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "ModuDoc-Android")
            useCaches = false
        }
        try {
            if (conn.responseCode == 404) return@withContext null // 아직 릴리스 없음
            if (conn.responseCode != 200) error("서버 응답 ${conn.responseCode}")
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val tag = json.optString("tag_name")
            val code = Regex("\\d+").find(tag)?.value?.toIntOrNull() ?: return@withContext null
            if (code <= currentCode) return@withContext null
            val assets = json.optJSONArray("assets") ?: return@withContext null
            var url: String? = null; var size = -1L
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name").endsWith(".apk", ignoreCase = true)) { url = a.optString("browser_download_url"); size = a.optLong("size", -1); break }
            }
            if (url.isNullOrEmpty() || !url.startsWith("https://")) return@withContext null
            val title = json.optString("name").ifBlank { tag }
            Update(code, title, json.optString("body").trim(), url, size)
        } finally { conn.disconnect() }
    }

    /** APK 받기 (진행률 콜백) */
    suspend fun download(context: Context, u: Update, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "update").apply { deleteRecursively(); mkdirs() }
        val out = File(dir, "modudoc-${u.versionCode}.apk")
        var url = URL(u.apkUrl)
        var conn: HttpURLConnection
        var redirects = 0
        while (true) {
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000; readTimeout = 20000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "ModuDoc-Android")
            }
            val code = conn.responseCode
            if (code in 300..399 && redirects < 5) {
                val loc = conn.getHeaderField("Location") ?: error("다운로드 주소 오류")
                conn.disconnect()
                url = URL(url, loc)
                if (url.protocol != "https") error("안전하지 않은 다운로드 주소")
                redirects++
                continue
            }
            if (code != 200) error("다운로드 실패 (응답 $code)")
            break
        }
        try {
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: u.size
            conn.inputStream.use { ins ->
                out.outputStream().use { os ->
                    val buf = ByteArray(128 * 1024)
                    var done = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = ins.read(buf)
                        if (n < 0) break
                        os.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress(done.toFloat() / total)
                    }
                }
            }
        } finally { conn.disconnect() }
        verify(context, out, u.versionCode)
        out
    }

    /** 같은 앱인지, 더 높은 버전인지, 같은 서명 키인지 확인 (다른 사람이 만든 APK 설치 방지) */
    private fun verify(context: Context, apk: File, expectCode: Int) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        val info = pm.getPackageArchiveInfo(apk.absolutePath, flags) ?: run { apk.delete(); error("받은 파일이 올바른 앱 설치 파일이 아닙니다") }
        if (info.packageName != context.packageName) { apk.delete(); error("다른 앱의 설치 파일입니다") }
        @Suppress("DEPRECATION")
        val newCode = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toInt() else info.versionCode
        if (newCode <= currentCode) { apk.delete(); error("이미 최신 버전입니다") }
        val mine = certs(pm.getPackageInfo(context.packageName, flags))
        val theirs = certs(info)
        if (mine.isNotEmpty() && theirs.isNotEmpty() && mine != theirs) { apk.delete(); error("서명이 달라 설치할 수 없습니다 (공식 버전이 아님)") }
    }

    private fun certs(p: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= 28) p.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }
        else @Suppress("DEPRECATION") p.signatures
        return sigs.orEmpty().map { s -> MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
    }

    /** "출처를 알 수 없는 앱 설치" 허용 여부 */
    fun canInstall(context: Context) = Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    /** 이 앱의 "출처를 알 수 없는 앱 설치" 허용 설정 화면 */
    fun allowInstallIntent(context: Context) =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))

    /** 설치 화면 열기 (안드로이드가 "업데이트하시겠습니까?" 를 한 번 묻는다) */
    fun installIntent(context: Context, apk: File): Intent {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", apk)
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

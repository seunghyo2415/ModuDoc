package com.modudoc.app.data

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.modudoc.core.DocFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/** SAF(Storage Access Framework) 기반 파일 접근 도우미 — 저장소 권한 없이 동작 */
object FileAccess {
    data class Meta(val name: String, val size: Long, val mime: String?)

    fun meta(context: Context, uri: Uri): Meta {
        var name: String? = null
        var size = -1L
        if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val si = c.getColumnIndex(OpenableColumns.SIZE)
                        if (ni >= 0) name = c.getString(ni)
                        if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                    }
                }
            }
        } else if (uri.scheme == ContentResolver.SCHEME_FILE) {
            uri.path?.let { File(it) }?.let { name = it.name; size = it.length() }
        }
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        return Meta(name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "문서", size, mime)
    }

    /** 이름 → MIME → 파일 시그니처 순으로 형식 판별 */
    fun detectFormat(meta: Meta, local: File?): DocFormat {
        val byName = DocFormat.fromName(meta.name)
        if (byName != DocFormat.UNKNOWN) return byName
        val byMime = DocFormat.fromMime(meta.mime)
        if (byMime != DocFormat.UNKNOWN) return byMime
        return local?.let { DocFormat.sniff(it) } ?: DocFormat.UNKNOWN
    }

    fun takePersistable(context: Context, uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }.onFailure {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
    }

    /** Uri 내용을 앱 캐시로 복사 (진행률 콜백). 같은 Uri+크기면 재사용 */
    suspend fun copyToCache(context: Context, uri: Uri, meta: Meta, onProgress: (Float) -> Unit = {}): File = withContext(Dispatchers.IO) {
        val key = MessageDigest.getInstance("SHA-1").digest("$uri|${meta.size}|${meta.name}".toByteArray())
            .joinToString("") { "%02x".format(it) }.take(20)
        val dir = File(context.cacheDir, "open/$key").apply { mkdirs() }
        val safeName = meta.name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "document" }
        val out = File(dir, safeName)
        if (out.exists() && meta.size > 0 && out.length() == meta.size) { onProgress(1f); return@withContext out }
        val input = context.contentResolver.openInputStream(uri) ?: error("파일을 열 수 없습니다")
        input.use { ins -> out.outputStream().use { copyWithProgress(ins, it, meta.size, onProgress) } }
        out
    }

    fun copyWithProgress(input: InputStream, output: OutputStream, total: Long, onProgress: (Float) -> Unit) {
        val buf = ByteArray(256 * 1024)
        var done = 0L
        var lastReport = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            output.write(buf, 0, n)
            done += n
            if (total > 0 && done - lastReport > 512 * 1024) { onProgress(done.toFloat() / total); lastReport = done }
        }
        onProgress(1f)
    }

    /** 로컬 파일을 Uri 로 저장 (덮어쓰기) */
    suspend fun writeFileToUri(context: Context, src: File, dest: Uri) = withContext(Dispatchers.IO) {
        val os = context.contentResolver.openOutputStream(dest, "wt") ?: context.contentResolver.openOutputStream(dest)
            ?: error("저장 위치를 열 수 없습니다")
        os.use { o -> src.inputStream().use { it.copyTo(o) } }
    }

    suspend fun writeToUri(context: Context, dest: Uri, block: (OutputStream) -> Unit) = withContext(Dispatchers.IO) {
        val os = context.contentResolver.openOutputStream(dest, "wt") ?: context.contentResolver.openOutputStream(dest)
            ?: error("저장 위치를 열 수 없습니다")
        os.use(block)
    }

    /** 폴더(OpenDocumentTree) 안에 새 파일 생성 */
    fun createInTree(context: Context, tree: Uri, name: String, mime: String): Uri? {
        val dir = DocumentFile.fromTreeUri(context, tree) ?: return null
        var candidate = name
        var i = 1
        val base = name.substringBeforeLast('.'); val ext = name.substringAfterLast('.', "")
        while (dir.findFile(candidate) != null) { candidate = "$base ($i)${if (ext.isNotEmpty()) ".$ext" else ""}"; i++ }
        return dir.createFile(mime, candidate)?.uri
    }

    fun baseName(name: String) = name.substringBeforeLast('.')

    fun formatSize(bytes: Long): String = when {
        bytes < 0 -> ""
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
        else -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
    }

    /** 공유 인텐트 (FileProvider 로 앱 캐시 파일 공유) */
    fun shareIntent(context: Context, file: File, mime: String): Intent {
        val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", file)
        return Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            "공유",
        )
    }
}

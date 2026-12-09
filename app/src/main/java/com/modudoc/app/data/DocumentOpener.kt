package com.modudoc.app.data

import android.content.Context
import android.net.Uri
import com.modudoc.core.DocFormat
import java.io.File

/** 열린 문서: 원본 Uri + 앱 캐시 복사본 */
data class OpenedDoc(val uri: Uri, val meta: FileAccess.Meta, val file: File, val format: DocFormat) {
    val name get() = meta.name
}

object DocumentOpener {
    suspend fun open(context: Context, uriString: String, recordRecent: Boolean = true, onProgress: (Float) -> Unit = {}): OpenedDoc {
        val uri = Uri.parse(uriString)
        val meta = FileAccess.meta(context, uri)
        val file = try {
            FileAccess.copyToCache(context, uri, meta, onProgress)
        } catch (e: SecurityException) {
            throw IllegalStateException("파일 접근 권한이 없습니다. 파일을 다시 선택해 주세요.", e)
        } catch (e: java.io.FileNotFoundException) {
            throw IllegalStateException("파일을 찾을 수 없습니다. 이동되었거나 삭제되었을 수 있습니다.", e)
        }
        val format = FileAccess.detectFormat(meta, file)
        if (recordRecent) RecentStore(context).touch(uriString, meta.name, format, if (meta.size >= 0) meta.size else file.length())
        return OpenedDoc(uri, meta, file, format)
    }
}

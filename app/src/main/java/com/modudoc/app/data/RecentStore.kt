package com.modudoc.app.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.modudoc.core.DocFormat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

data class RecentFile(
    val uri: String,
    val name: String,
    val format: DocFormat,
    val size: Long,
    val openedAt: Long,
    val favorite: Boolean,
)

private val Context.dataStore by preferencesDataStore(name = "modudoc")

/**
 * 최근 파일·즐겨찾기 — 기기 내부(DataStore)에만 저장. 서버 전송 없음.
 */
class RecentStore(private val context: Context) {
    private val key = stringPreferencesKey("recent_files")

    val files: Flow<List<RecentFile>> = context.dataStore.data.map { prefs -> decode(prefs[key]) }

    private fun decode(json: String?): List<RecentFile> {
        if (json.isNullOrEmpty()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                RecentFile(
                    o.getString("uri"), o.getString("name"),
                    runCatching { DocFormat.valueOf(o.getString("format")) }.getOrDefault(DocFormat.UNKNOWN),
                    o.optLong("size", -1), o.optLong("openedAt"), o.optBoolean("favorite"),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun encode(list: List<RecentFile>): String = JSONArray().apply {
        list.forEach { f ->
            put(JSONObject().put("uri", f.uri).put("name", f.name).put("format", f.format.name)
                .put("size", f.size).put("openedAt", f.openedAt).put("favorite", f.favorite))
        }
    }.toString()

    private suspend fun update(block: (List<RecentFile>) -> List<RecentFile>) {
        context.dataStore.edit { prefs -> prefs[key] = encode(block(decode(prefs[key]))) }
    }

    suspend fun touch(uri: String, name: String, format: DocFormat, size: Long) = update { list ->
        val old = list.firstOrNull { it.uri == uri }
        val entry = RecentFile(uri, name, format, size, System.currentTimeMillis(), old?.favorite ?: false)
        (listOf(entry) + list.filter { it.uri != uri }).let { l ->
            // 즐겨찾기는 유지하고 일반 기록은 최대 200개
            val favs = l.filter { it.favorite }
            val others = l.filter { !it.favorite }.take(200)
            l.filter { it in favs || it in others }
        }
    }

    suspend fun setFavorite(uri: String, favorite: Boolean) = update { list -> list.map { if (it.uri == uri) it.copy(favorite = favorite) else it } }
    suspend fun remove(uri: String) = update { list -> list.filter { it.uri != uri } }
    suspend fun clearHistory() = update { list -> list.filter { it.favorite } }
}

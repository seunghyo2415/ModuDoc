package com.modudoc.app.feature.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.modudoc.app.data.RecentFile
import com.modudoc.app.data.RecentStore
import com.modudoc.core.DocFormat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class HomeFilter(val label: String, val formats: Set<DocFormat>?) {
    ALL("전체", null),
    FAVORITE("즐겨찾기", null),
    HWP("한글", setOf(DocFormat.HWP, DocFormat.HWPX)),
    DOCX("워드", setOf(DocFormat.DOCX)),
    XLSX("엑셀", setOf(DocFormat.XLSX)),
    PPTX("PPT", setOf(DocFormat.PPTX)),
    PDF("PDF", setOf(DocFormat.PDF)),
    IMAGE("이미지", setOf(DocFormat.IMAGE)),
    TXT("텍스트", setOf(DocFormat.TXT)),
}

class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val store = RecentStore(app)
    val filter = MutableStateFlow(HomeFilter.ALL)
    val query = MutableStateFlow("")

    val files: StateFlow<List<RecentFile>> = combine(store.files, filter, query) { list, f, q ->
        list.filter { r ->
            (when (f) {
                HomeFilter.ALL -> true
                HomeFilter.FAVORITE -> r.favorite
                else -> r.format in f.formats!!
            }) && (q.isBlank() || r.name.contains(q.trim(), ignoreCase = true))
        }.sortedWith(compareByDescending<RecentFile> { f == HomeFilter.FAVORITE && it.favorite }.thenByDescending { it.openedAt })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun toggleFavorite(r: RecentFile) = viewModelScope.launch { store.setFavorite(r.uri, !r.favorite) }
    fun remove(r: RecentFile) = viewModelScope.launch { store.remove(r.uri) }
    fun clearHistory() = viewModelScope.launch { store.clearHistory() }
}

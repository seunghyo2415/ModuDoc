package com.modudoc.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** 칩 형태의 단일 선택 옵션 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChoiceRow(title: String, options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { o -> FilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text(label(o)) }) }
        }
    }
}

/** "1-3, 5, 8-" 형식의 페이지 범위를 0 기반 인덱스 목록으로 변환 */
fun parsePageRanges(text: String, pageCount: Int): List<Int>? {
    if (text.isBlank()) return null
    val out = LinkedHashSet<Int>()
    for (part in text.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }) {
        val m = Regex("^(\\d*)\\s*-\\s*(\\d*)$").find(part)
        if (m != null) {
            val a = m.groupValues[1].toIntOrNull() ?: 1
            val b = m.groupValues[2].toIntOrNull() ?: pageCount
            if (a < 1 || b > pageCount || a > b) return null
            for (p in a..b) out.add(p - 1)
        } else {
            val p = part.toIntOrNull() ?: return null
            if (p < 1 || p > pageCount) return null
            out.add(p - 1)
        }
    }
    return out.toList()
}

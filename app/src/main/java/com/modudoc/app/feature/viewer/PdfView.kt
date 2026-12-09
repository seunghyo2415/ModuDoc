package com.modudoc.app.feature.viewer

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.modudoc.app.ui.components.freePanZoom
import kotlinx.coroutines.delay

/**
 * PDF 페이지 목록 뷰. 두 손가락 확대(1~5배), 두 번 탭 확대, 확대 시 대각선 포함 자유 이동.
 * 화면에 보이는 페이지만 렌더링(지연 로딩)하므로 수백 페이지 문서도 메모리를 적게 쓴다.
 */
@Composable
fun PdfView(pages: PdfPages, modifier: Modifier = Modifier, listState: LazyListState = rememberLazyListState(), overlay: (@Composable (Int) -> Unit)? = null) {
    var scale by remember { mutableFloatStateOf(1f) }
    var settledScale by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(scale) { delay(250); settledScale = scale }
    val hScroll = rememberScrollState()
    // 확대하면 가로 폭이 다음 레이아웃에서야 늘어나므로, 목표 가로 위치를 보관했다가 크기 변경 후 적용
    var pendingX by remember { mutableStateOf<Float?>(null) }
    fun zoomTo(ns: Float, c: androidx.compose.ui.geometry.Offset) {
        val rz = ns / scale
        if (rz == 1f) return
        pendingX = (((pendingX ?: hScroll.value.toFloat()) + c.x) * rz - c.x).coerceAtLeast(0f)
        listState.dispatchRawDelta((listState.firstVisibleItemScrollOffset + c.y) * (rz - 1f))
        scale = ns
    }

    BoxWithConstraints(
        modifier.fillMaxSize().background(Color(0xFF5F6368))
            .freePanZoom(
                hScroll, panEnabled = true,
                onPanY = { listState.dispatchRawDelta(it) },
                onZoom = { z, c -> zoomTo((scale * z).coerceIn(1f, 5f), c) }, // 두 손가락 중심점 기준 확대
            )
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { c ->
                    zoomTo(if (scale > 1.4f) 1f else 2.5f, c)
                })
            },
    ) {
        val density = LocalDensity.current
        val viewW = maxWidth
        val contentW = viewW * scale
        val renderPx = with(density) { (viewW * settledScale).toPx() }.toInt().let { (it / 64) * 64 }.coerceIn(320, 3600)
        Box(Modifier.fillMaxSize().horizontalScroll(hScroll, enabled = false)) {
            LazyColumn(
                state = listState,
                modifier = Modifier.width(contentW).fillMaxSize().onSizeChanged {
                    pendingX?.let { x -> pendingX = null; hScroll.dispatchRawDelta(x - hScroll.value) }
                },
                contentPadding = PaddingValues(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(pages.count) { i ->
                    val (pw, ph) = pages.sizes[i]
                    Box(Modifier.fillMaxWidth().padding(horizontal = 6.dp).aspectRatio(pw.toFloat() / ph.coerceAtLeast(1)).background(Color.White)) {
                        PageImage(pages, i, renderPx)
                        overlay?.invoke(i)
                    }
                }
            }
        }
        val current = listState.firstVisibleItemIndex + 1
        Text(
            "$current / ${pages.count}" + if (scale > 1.01f) "  ·  ${(scale * 100).toInt()}%" else "",
            color = Color.White, style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp).clip(RoundedCornerShape(12.dp))
                .background(Color(0x99000000)).padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun PageImage(pages: PdfPages, index: Int, widthPx: Int) {
    var bmp by remember(index) { mutableStateOf<Bitmap?>(pages.cached(index, widthPx)) }
    LaunchedEffect(index, widthPx) {
        bmp = runCatching { pages.render(index, widthPx) }.getOrNull() ?: bmp
    }
    bmp?.let { Image(it.asImageBitmap(), contentDescription = "${index + 1} 페이지", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
}

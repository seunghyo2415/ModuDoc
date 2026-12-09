package com.modudoc.app.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlinx.coroutines.launch

/**
 * 세로 목록(LazyColumn) + 가로 스크롤 화면을 "대각선으로도" 자유롭게 움직이고, 두 손가락으로 확대/축소하게 해 주는 제스처.
 *
 * - 한 손가락: 세로 이동은 목록이 그대로 처리(관성 포함), 가로 이동은 여기서 [hScroll] 에 함께 적용한다.
 *   → 가로/세로가 동시에 움직이므로 대각선 이동이 된다. (가로 스크롤 자체는 enabled=false 로 두고 이 제스처가 구동)
 * - 두 손가락: [onZoom](배율 변화, 두 손가락 중심점) 호출 + 두 손가락 이동은 [onPanY]/가로 스크롤로 적용.
 */
@Composable
fun Modifier.freePanZoom(
    hScroll: ScrollState,
    panEnabled: Boolean = true,
    onPanY: (Float) -> Unit,
    onZoom: (zoom: Float, centroid: Offset) -> Unit,
): Modifier {
    val scope = rememberCoroutineScope()
    val fling: FlingBehavior = ScrollableDefaults.flingBehavior()
    val pan by rememberUpdatedState(panEnabled)
    val zoomCb by rememberUpdatedState(onZoom)
    val panYCb by rememberUpdatedState(onPanY)
    return this.pointerInput(hScroll) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            scope.launch { hScroll.stopScroll() }
            val tracker = VelocityTracker()
            var multi = false
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val pressed = event.changes.filter { it.pressed }
                if (pressed.size >= 2) {
                    multi = true
                    val z = event.calculateZoom()
                    val c = event.calculateCentroid()
                    val p = event.calculatePan()
                    if (z != 1f && c != Offset.Unspecified) zoomCb(z, c)
                    if (p.x != 0f) hScroll.dispatchRawDelta(-p.x)
                    if (p.y != 0f) panYCb(-p.y)
                    event.changes.forEach { it.consume() }
                } else if (pressed.size == 1 && !multi && pan) {
                    val ch = pressed[0]
                    tracker.addPosition(ch.uptimeMillis, ch.position)
                    val dx = ch.position.x - ch.previousPosition.x
                    if (dx != 0f) hScroll.dispatchRawDelta(-dx) // 소비하지 않음 → 세로는 목록이 처리
                }
            } while (event.changes.any { it.pressed })
            if (!multi && pan) {
                val vx = runCatching { tracker.calculateVelocity().x }.getOrDefault(0f)
                if (kotlin.math.abs(vx) > 300f) scope.launch { hScroll.scroll { with(fling) { performFling(-vx) } } }
            }
        }
    }
}

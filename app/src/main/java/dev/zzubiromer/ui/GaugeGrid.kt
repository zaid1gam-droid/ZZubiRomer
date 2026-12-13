package dev.zzubiromer.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.zIndex
import dev.zzubiromer.core.LoggerParam

/**
 * The dashboard's gauges, arranged like icons on an Android home screen: hold one and drag it to
 * a new place. Holding without moving opens its settings on letting go; a tap changes its units.
 */
@Composable
internal fun GaugeGrid(
    shown: List<LoggerParam>,
    cells: GridCells,
    onTap: (LoggerParam) -> Unit,
    onEdit: (LoggerParam) -> Unit,
    onMove: (String, String) -> Unit,
    onDrop: () -> Unit,
    /** Takes the space of two, or with [halves], half the width. */
    big: (LoggerParam) -> Boolean,
    halves: Boolean,
    modifier: Modifier = Modifier,
    gauge: @Composable (LoggerParam) -> Unit,
) {
    val grid = rememberLazyGridState()
    val haptic = LocalHapticFeedback.current
    val byId by rememberUpdatedState(shown.associateBy { it.id })
    val tap by rememberUpdatedState(onTap)
    val edit by rememberUpdatedState(onEdit)
    val move by rememberUpdatedState(onMove)
    val drop by rememberUpdatedState(onDrop)

    var held by remember { mutableStateOf<String?>(null) }
    var moving by remember { mutableStateOf(false) }
    var pointer by remember { mutableStateOf(Offset.Zero) }
    var grab by remember { mutableStateOf(Offset.Zero) }
    /** The gauge last swapped with; not swapped back until the finger has left it. */
    var last by remember { mutableStateOf<String?>(null) }

    fun itemAt(p: Offset): LazyGridItemInfo? = grid.layoutInfo.visibleItemsInfo.firstOrNull {
        p.x >= it.offset.x && p.x < it.offset.x + it.size.width && p.y >= it.offset.y && p.y < it.offset.y + it.size.height
    }

    fun swapIfOver() {
        val id = held ?: return
        val under = itemAt(pointer)?.key as? String
        if (under == null || under == id) { last = null; return }
        if (under == last) return
        last = under
        // Keep the scroll position, rather than following the gauge that was first.
        grid.requestScrollToItem(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset)
        move(id, under)
    }

    // Dragging to the top or bottom edge scrolls.
    LaunchedEffect(moving) {
        while (moving) {
            withFrameMillis { }
            val height = grid.layoutInfo.viewportSize.height.toFloat()
            val edge = height * 0.12f
            val speed = when {
                pointer.y < edge -> -(edge - pointer.y) / edge
                pointer.y > height - edge -> (pointer.y - (height - edge)) / edge
                else -> 0f
            }.coerceIn(-1f, 1f)
            if (speed != 0f) { grid.scrollBy(speed * 22f); swapIfOver() }
        }
    }

    LazyVerticalGrid(
        columns = cells,
        state = grid,
        modifier = modifier.pointerInput(grid) {
            awaitEachGesture {
                // Switches and buttons inside a gauge take their own touches.
                val down = awaitFirstDown()
                val item = itemAt(down.position) ?: return@awaitEachGesture
                val id = item.key as? String ?: return@awaitEachGesture
                try {
                    withTimeout(viewConfiguration.longPressTimeoutMillis) {
                        waitForUpOrCancellation()?.let { it.consume(); byId[id]?.let(tap) }
                    }
                    return@awaitEachGesture
                } catch (e: PointerEventTimeoutCancellationException) {
                    // Held: carry on below.
                }
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                // Scrolling while it was held may have moved the gauge.
                val start = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id } ?: return@awaitEachGesture
                held = id
                pointer = down.position
                grab = down.position - start.offset.toOffset()
                last = null
                var total = Offset.Zero
                var finished = false
                try {
                    while (true) {
                        // Ahead of the grid's own scrolling.
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                        total = change.position - down.position
                        if (!moving && total.getDistance() > viewConfiguration.touchSlop) moving = true
                        val up = change.changedToUpIgnoreConsumed()
                        change.consume()
                        if (up) { finished = true; break }
                        if (moving) { pointer = change.position; swapIfOver() }
                    }
                } finally {
                    val moved = moving
                    held = null
                    moving = false
                    if (moved) drop() else if (finished) byId[id]?.let(edit)
                }
            }
        },
    ) {
        items(shown, key = { it.id }, span = { GridItemSpan(if (!big(it)) 1 else if (halves) maxOf(1, maxLineSpan / 2) else minOf(2, maxLineSpan)) }) { p ->
            val lifted = held == p.id
            Box(
                Modifier
                    .then(if (lifted) Modifier.zIndex(1f) else Modifier.animateItem())
                    .graphicsLayer {
                        if (!lifted) return@graphicsLayer
                        val at = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == p.id }
                        if (moving && at != null) {
                            val t = pointer - grab - at.offset.toOffset()
                            translationX = t.x
                            translationY = t.y
                        }
                        scaleX = 1.05f
                        scaleY = 1.05f
                        alpha = 0.92f
                    }
                    .semantics {
                        onClick("Change units") { tap(p); true }
                        onLongClick("Gauge settings") { edit(p); true }
                    },
            ) { gauge(p) }
        }
    }
}

internal val GAUGE_MIN = 165.dp

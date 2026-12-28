package me.pallino.ui.pool

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import me.pallino.ui.theme.Ink

/** A stretch of the list the rail goes through: its [label], where it starts and how many rows it has. */
internal data class RailStop(val label: String, val first: Int, val rows: Int)

/** How much of the rail each stop gets: the more tasks the more, but a long one doesn't squeeze the others. */
internal fun railShares(stops: List<RailStop>): List<Float> {
    val w = stops.map { 1f + sqrt(it.rows.toFloat()) }
    val all = w.sum()
    return w.map { it / all }
}

/** The row at [part] (0 to 1) of the rail. */
internal fun rowAt(stops: List<RailStop>, part: Float): Pair<RailStop, Int> {
    val shares = railShares(stops)
    var left = part.coerceIn(0f, 1f)
    stops.forEachIndexed { i, s ->
        if (left <= shares[i] || i == stops.lastIndex) return s to s.first + ((left / shares[i]).coerceIn(0f, 1f) * (s.rows - 1).coerceAtLeast(0)).roundToInt()
        left -= shares[i]
    }
    error("no stops")
}

/** Where [row] is on the rail, 0 to 1. */
internal fun partOf(stops: List<RailStop>, row: Int): Float {
    val shares = railShares(stops)
    val i = stops.indexOfLast { it.first <= row }
    if (i < 0) return 0f
    return shares.take(i).sum() + shares[i] * ((row - stops[i].first).toFloat() / stops[i].rows.coerceAtLeast(1)).coerceIn(0f, 1f)
}

/** The rail is there for lists longer than this many screens. */
private const val LONG = 2.5f

/** How long the rail stays once the list is still, in milliseconds: the time to reach it. */
private const val REACH = 1_200L

/** How tall what one drags is. */
private val THUMB = 36.dp

/**
 * A long list by date, at the right edge: dragged, it goes from today to months from now, saying where one is. It is there
 * only while the list moves and a moment after: at rest there is nothing, and the edge scrolls as the rest does. Only a
 * quicker way for the finger: with a screen reader the headers are what one goes through.
 */
@Composable
internal fun PoolRail(list: LazyListState, stops: List<RailStop>, modifier: Modifier = Modifier) {
    val long by remember(list) { derivedStateOf { list.layoutInfo.let { it.visibleItemsInfo.isNotEmpty() && it.totalItemsCount > it.visibleItemsInfo.size * LONG } } }
    if (stops.size < 2) return
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val now by rememberUpdatedState(stops)
    var dragged by remember { mutableStateOf<RailStop?>(null) }
    var finger by remember { mutableFloatStateOf(0f) }
    var moving by remember { mutableStateOf(false) }
    LaunchedEffect(list) {
        // how many rows are seen changes as it scrolls, and with it whether it is long: once there, the rail stays until it is still
        snapshotFlow { dragged != null || list.isScrollInProgress && (moving || long) }.collectLatest { on ->
            if (!on) delay(REACH)
            moving = on
        }
    }
    BoxWithConstraints(modifier.fillMaxHeight().padding(vertical = 12.dp).clearAndSetSemantics {}) {
        val height = constraints.maxHeight.toFloat()
        val at by remember(list, stops) { derivedStateOf { partOf(stops, list.firstVisibleItemIndex) } }
        // [tall] centred on where one is, never out of the rail
        fun Density.top(tall: Dp) = ((if (dragged != null) finger else at * height) - tall.toPx() / 2).coerceIn(0f, (height - tall.toPx()).coerceAtLeast(0f)).roundToInt()
        AnimatedVisibility(moving, Modifier.align(Alignment.CenterEnd), enter = fadeIn(tween(120)), exit = fadeOut(tween(400))) {
            Box(
                Modifier.fillMaxHeight().width(26.dp).systemGestureExclusion().pointerInput(Unit) {
                    fun go(to: Float) {
                        finger = to.coerceIn(0f, size.height.toFloat())
                        val (stop, row) = rowAt(now, finger / size.height)
                        if (dragged != null && dragged != stop) haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                        dragged = stop
                        scope.launch { list.scrollToItem(row) }
                    }
                    detectVerticalDragGestures(onDragStart = { go(it.y) }, onDragEnd = { dragged = null }, onDragCancel = { dragged = null }) { change, _ -> change.consume(); go(change.position.y) }
                },
            ) {
                val wide by animateDpAsState(if (dragged != null) 6.dp else 4.dp, label = "rail")
                Box(Modifier.align(Alignment.TopEnd).offset { IntOffset(-4.dp.roundToPx(), top(THUMB)) }.size(width = wide, height = THUMB).background(if (dragged != null) Ink.Accent else Ink.Outline, CircleShape))
            }
        }
        var said by remember { mutableIntStateOf(0) }
        AnimatedVisibility(
            dragged != null, Modifier.align(Alignment.TopEnd).onSizeChanged { said = it.height }.offset { IntOffset(-34.dp.roundToPx(), top(said.toDp())) },
            enter = fadeIn(), exit = fadeOut(),
        ) {
            var last by remember { mutableStateOf("") }
            dragged?.let { last = it.label }
            Text(last, color = Ink.OnAccent, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.background(Ink.Accent, RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = 9.dp))
        }
    }
}

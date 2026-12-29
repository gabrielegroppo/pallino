package me.pallino.ui.timeline

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.pallino.data.TaskId
import me.pallino.logic.timeline.DayScale
import me.pallino.logic.timeline.LineRow
import me.pallino.logic.timeline.TimelineItem
import java.time.LocalTime

/**
 * The task of the line a finger has hold of, if any: held a moment it is lifted, and goes up and down the day; by the end of
 * its pill it gets longer and shorter. What it becomes ([shown]) is read as it goes; let go, it stays as it was left until
 * the plan says the same.
 */
@Stable
internal class LineDrag(private val density: Float) {
    /** Where each row begins, in pixels down the line, by its [keyOf], and each room [After] one. What is drawn follows it. */
    val tops = mutableStateMapOf<Any, Float>()

    var held by mutableStateOf<TaskId?>(null)
        private set
    var byItsEnd by mutableStateOf(false)
        private set

    /** How far it was taken, in pixels. */
    var gone by mutableFloatStateOf(0f)
        private set

    /** Nothing holds it any more. */
    var letGo by mutableStateOf(false)
        private set
    private var start by mutableIntStateOf(0)
    private var minutes by mutableStateOf<Int?>(null)

    private var was: TimelineItem.Block? = null
    private var scale = DayScale(emptyList())
    private var top = 0f
    private var finger = 0f

    /** Where the end that is pulled was, down the line, for one that goes on behind others; none for one with its pill in its row. */
    private var end: Float? = null

    /** Which minute is where, on a line of this [shape]. */
    fun scaleOf(shape: LineShape) = DayScale(shape.line.flatMap { item ->
        val top = keyOf(item)?.let(tops::get)?.div(density) ?: return@flatMap emptyList()
        when (item) {
            is TimelineItem.Timed -> listOf(LineRow(top, item.startMinute, top + shape.ownPill(item).value, item.endMinute)) +
                shape.after(item).mapNotNull { (one, down) -> tops[After(keyOf(item)!!)]?.let { LineRow(it / density + down.value, one.endMinute) } }
            is TimelineItem.Now -> listOf(LineRow(top, item.time.hour * 60 + item.time.minute, exact = false))
            is TimelineItem.Free -> emptyList()
        }
    })

    /** Lifted, to go to another time: the finger is at [at], down its row. */
    fun lift(b: TimelineItem.Block, shape: LineShape, at: Float) {
        take(b, at)
        scale = scaleOf(shape)
    }

    /** Taken by the end of its pill. */
    fun stretch(b: TimelineItem.Block, at: Float) {
        take(b, at)
        byItsEnd = true
    }

    /** Taken by its end, behind others: the finger is at [at], down the row or the room [place]. */
    fun stretchBehind(b: TimelineItem.Block, shape: LineShape, place: Any, at: Float) {
        take(b, (tops[place] ?: 0f) + at - (tops[keyOf(b)] ?: 0f))
        byItsEnd = true
        scale = scaleOf(shape)
        end = scale.placeOf(b.endMinute) * density
    }

    /** Where the end of [one], which goes on behind others, is now, in pixels down the line. */
    fun endOf(one: TimelineItem.Timed, scale: DayScale): Float =
        end?.takeIf { one is TimelineItem.Block && held == one.task.id }?.plus(gone) ?: (scale.placeOf(one.endMinute) * density)

    private fun take(b: TimelineItem.Block, at: Float) {
        was = b
        held = b.task.id
        byItsEnd = false
        letGo = false
        gone = 0f
        end = null
        start = b.startMinute
        minutes = b.minutes
        top = tops[keyOf(b)] ?: 0f
        finger = at
    }

    /** Taken [pixels] further; whether that changes what it becomes. */
    fun by(pixels: Float): Boolean {
        val b = was ?: return false
        if (letGo) return false
        gone += pixels
        val before = start to minutes
        val from = end
        if (byItsEnd && from != null) {
            // there the line is as the others need it, and no ruler
            gone = gone.coerceAtLeast(top + DayScale.STEP * density - from)
            minutes = (scale.minuteAt((from + gone) / density) - b.startMinute).coerceIn(DayScale.STEP, 24 * 60 - b.startMinute)
        } else if (byItsEnd) {
            // no further than what it can last: a pill that never ends would never let the page stop
            val length = b.minutes ?: 0
            gone = gone.coerceIn((DayScale.STEP - length).coerceAtMost(0) * density, (24 * 60 - b.startMinute - length).coerceAtLeast(0) * density)
            minutes = DayScale.lengthOf(b.minutes, b.startMinute, gone / density)
        } else start = scale.minuteAt((top + gone) / density)
        return before != start to minutes
    }

    /** Let go: what is to be done, or null when it is as it was. */
    fun drop(): TimelineAction? {
        val b = was ?: return null
        val action = when {
            letGo -> null
            byItsEnd -> minutes?.takeIf { it != b.minutes }?.let { TimelineAction.Resized(b.task.id, it) }
            else -> start.takeIf { it != b.startMinute }?.let { TimelineAction.Moved(b.task.id, clockOf(it)) }
        }
        if (action == null) clear() else letGo = true
        return action
    }

    fun clear() {
        held = null
        was = null
        byItsEnd = false
        letGo = false
        gone = 0f
        end = null
    }

    /** [b] as it is while it is held. */
    fun shown(b: TimelineItem.Block): TimelineItem.Block = if (held != b.task.id) b else b.copy(start = clockOf(start), minutes = minutes)

    /** Anything on the line, as it is while it is held. */
    fun live(item: TimelineItem.Timed): TimelineItem.Timed = if (item is TimelineItem.Block) shown(item) else item

    fun isHeld(item: TimelineItem.Timed) = item is TimelineItem.Block && held == item.task.id

    /** Held and away from its place. */
    fun isLifted(item: TimelineItem.Timed) = !byItsEnd && isHeld(item)

    /** How much longer or shorter the pill of [id] is under the finger. */
    fun stretched(id: TaskId): Dp = if (held == id && byItsEnd && end == null) (gone / density).dp else 0.dp

    /** Where the finger is, in pixels under the top of what is seen of the line, [scrolled] by so much. */
    fun fingerAt(scrolled: Int): Float? = if (held == null || letGo) null else top + finger + gone - scrolled

    companion object {
        /** What the place of [item] is kept by; free time has none, as it is only what is between two others. */
        fun keyOf(item: TimelineItem): Any? = when (item) {
            is TimelineItem.Block -> item.task.id
            is TimelineItem.Event -> item.event.id to item.start
            is TimelineItem.Now -> "now"
            is TimelineItem.Free -> null
        }

        private fun clockOf(minute: Int): LocalTime = LocalTime.of(minute / 60, minute % 60)
    }
}

/** Held a moment, [b] is lifted from the line, of this [shape], and goes where the finger does. A tick is felt at each time it passes. */
@Composable
internal fun Modifier.lifts(drag: LineDrag, b: TimelineItem.Block, shape: LineShape, onAction: (TimelineAction) -> Unit): Modifier {
    val haptic = LocalHapticFeedback.current
    val now by rememberUpdatedState(Triple(b, shape, onAction))
    return pointerInput(b.task.id) {
        detectDragGesturesAfterLongPress(
            onDragStart = { drag.lift(now.first, now.second, it.y); haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
            onDrag = { change, amount ->
                change.consume()
                if (drag.by(amount.y)) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
            },
            onDragEnd = { drag.drop()?.let(now.third) },
            // taken by its end meanwhile, it is that which goes on
            onDragCancel = { if (!drag.byItsEnd) drag.clear() },
        )
    }
}

/** The end of the pill of [b], from [from] down, is pulled to make it longer or shorter. A tap there still goes to what is under it. */
@Composable
internal fun Modifier.stretches(drag: LineDrag, b: TimelineItem.Block, from: Dp, onAction: (TimelineAction) -> Unit): Modifier =
    pulls(drag, b, { it.y >= from.toPx() }, { drag.stretch(b, it) }, onAction)

/** The end of [b], which is [ends] down the row or the room [place] of others it goes on behind, is pulled from there. */
@Composable
internal fun Modifier.stretchesBehind(drag: LineDrag, b: TimelineItem.Block, shape: LineShape, place: Any, ends: Dp, onAction: (TimelineAction) -> Unit): Modifier =
    pulls(drag, b, { it.x in TimeColumn.toPx()..(TimeColumn + TrackColumn).toPx() && it.y in (ends - GripRoom).toPx()..maxOf(ends, GripRoom).toPx() }, { drag.stretchBehind(b, shape, place, it) }, onAction)

@Composable
private fun Modifier.pulls(drag: LineDrag, b: TimelineItem.Block, isThere: Density.(Offset) -> Boolean, take: (Float) -> Unit, onAction: (TimelineAction) -> Unit): Modifier {
    val haptic = LocalHapticFeedback.current
    val now by rememberUpdatedState(Triple(isThere, take, onAction))
    return pointerInput(b.task.id) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (!now.first(this, down.position)) return@awaitEachGesture
            var over = 0f
            val first = awaitVerticalTouchSlopOrCancellation(down.id) { change, past -> change.consume(); over = past } ?: return@awaitEachGesture
            now.second(down.position.y)
            drag.by(over)
            val ended = verticalDrag(first.id) { change ->
                val amount = change.positionChange().y
                change.consume()
                if (drag.by(amount)) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }
            if (ended) drag.drop()?.let(now.third) else drag.clear()
        }
    }
}

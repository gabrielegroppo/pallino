package me.pallino.ui.timeline

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.pallino.data.TaskId
import me.pallino.logic.timeline.DayScale
import me.pallino.logic.timeline.LineRow
import me.pallino.logic.timeline.TimelineItem
import java.time.LocalTime

/**
 * The task of the line that is chosen, by holding it a moment, and the one a finger has hold of. Lifted, it goes up and down the
 * day; once chosen, by the end of its pill it gets longer and shorter, till something else is touched. What it becomes ([shown])
 * is read as it goes; let go, it stays as it was left until the plan says the same. Where it isn't [on] none is chosen.
 */
@Stable
internal class LineDrag(val density: Float, private val on: Boolean = true) {
    /** Where each row begins, in pixels down the line, by its [keyOf], and each room [After] one. What is drawn follows it. */
    val tops = mutableStateMapOf<Any, Float>()

    /** The last one chosen, and whether it still is: let go of, it comes back among the others without fading first. */
    private var last by mutableStateOf<TaskId?>(null)
    private var isChosen by mutableStateOf(false)
    val chosen: TaskId? get() = last.takeIf { isChosen }

    var held by mutableStateOf<TaskId?>(null)
        private set
    var byItsEnd by mutableStateOf(false)
        private set

    /** A finger has hold of it now. */
    val isHolding get() = held != null && !letGo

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

    /** How far down the line [y] is, from the top of a [place] of it, in pixels. */
    fun down(place: Any, y: Float = 0f): Float = (tops[place] ?: 0f) + y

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

    /** Whether [item] can be chosen: what is done, of another space or of a calendar stays as it is. */
    fun takes(item: TimelineItem) = on && item is TimelineItem.Block && !item.elsewhere && !item.task.done

    /**
     * The pills at [y], in pixels down the line, the one in front first. One that begins with others is striped from there on, so
     * they are there too, though theirs is further down.
     */
    fun pillsAt(shape: LineShape, y: Float): List<TimelineItem.Timed> {
        val scale = scaleOf(shape)
        val timed = shape.line.filterIsInstance<TimelineItem.Timed>()
        fun top(one: TimelineItem.Timed) = tops[keyOf(one)] ?: Float.MAX_VALUE
        val there = timed.filter { one -> y >= top(one) && y <= if (shape.goesBehind(one)) scale.placeOf(one.endMinute) * density else top(one) + shape.ownPill(one).value * density }
        val too = timed.filter { other -> y < top(other) && there.any { shape.goesBehind(it, other) && it.startMinute == other.startMinute } }
        return there.reversed() + too
    }

    /** Which of the pills at [y] a finger that stays there takes: the one chosen, or the one in front. */
    fun takenAt(shape: LineShape, y: Float): TimelineItem.Block? =
        pillsAt(shape, y).filterIsInstance<TimelineItem.Block>().filter(::takes).let { ones -> ones.firstOrNull(::isChosen) ?: ones.firstOrNull() }

    /**
     * A tap on the pills at [y]: where there are two it chooses the one in front, then the next one behind it each time, and
     * with one chosen already also any other. False when there is nothing to choose, nor to leave.
     */
    fun pick(shape: LineShape, y: Float): Boolean {
        // the finger that was holding it goes up: no tap
        if (isHolding) return true
        val there = pillsAt(shape, y)
        val ones = there.filterIsInstance<TimelineItem.Block>().filter(::takes)
        val at = ones.indexOfFirst(::isChosen)
        when {
            at < 0 && ones.isNotEmpty() && (isChosen || there.size > 1) -> choose(ones.first().task.id)
            at >= 0 && ones.size > 1 -> choose(ones[(at + 1) % ones.size].task.id)
            isChosen -> leave()
            else -> return false
        }
        return true
    }

    private fun choose(id: TaskId) {
        last = id
        isChosen = true
    }

    /** Lifted, to go to another time: the finger is at [at], down its row. */
    fun lift(b: TimelineItem.Block, shape: LineShape, at: Float) {
        take(b, at)
        scale = scaleOf(shape)
    }

    /** Taken by the end of its pill, the finger at [at], down from its top. */
    fun stretch(b: TimelineItem.Block, shape: LineShape, at: Float) {
        take(b, at)
        byItsEnd = true
        if (!shape.goesBehind(b)) return
        scale = scaleOf(shape)
        end = scale.placeOf(b.endMinute) * density
    }

    /** Where the end of [one], which goes on behind others, is now, in pixels down the line. */
    fun endOf(one: TimelineItem.Timed, scale: DayScale): Float =
        end?.takeIf { one is TimelineItem.Block && held == one.task.id }?.plus(gone) ?: (scale.placeOf(one.endMinute) * density)

    private fun take(b: TimelineItem.Block, at: Float) {
        was = b
        held = b.task.id
        choose(b.task.id)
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

    /** Nothing is chosen any more. */
    fun leave() {
        clear()
        isChosen = false
    }

    fun isChosen(item: TimelineItem) = isChosen && isLast(item)

    /** The last one chosen, still or not. */
    fun isLast(item: TimelineItem) = item is TimelineItem.Block && last == item.task.id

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

/**
 * Held a moment, the one that is [who] under the finger is chosen, lifted from the line, of this [shape], and goes where the
 * finger does. A tick is felt at each time it passes. [place]: the row or the room this is, as [LineDrag.tops] has it.
 */
@Composable
internal fun Modifier.lifts(drag: LineDrag, shape: LineShape, place: Any, onAction: (TimelineAction) -> Unit, who: (Offset) -> TimelineItem.Block?): Modifier {
    val haptic = LocalHapticFeedback.current
    val now by rememberUpdatedState(Triple(shape, onAction, who))
    return pointerInput(place) {
        var lifted = false
        detectDragGesturesAfterLongPress(
            onDragStart = { at ->
                val b = now.third(at)
                lifted = b != null
                if (b != null) {
                    drag.lift(b, now.first, drag.down(place, at.y) - drag.down(b.task.id))
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }
            },
            onDrag = { change, amount ->
                if (lifted) {
                    change.consume()
                    if (drag.by(amount.y)) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                }
            },
            onDragEnd = { if (lifted) drag.drop()?.let(now.second) },
            // taken by its end meanwhile, it is that which goes on
            onDragCancel = { if (lifted && !drag.byItsEnd) drag.clear() },
        )
    }
}

/** A tap on the pills of a [place] of the line chooses among those that are there ([LineDrag.pick]), or it is as one on the rest of it. */
@Composable
internal fun Modifier.picks(drag: LineDrag, shape: LineShape, place: Any, otherwise: () -> Unit = {}): Modifier {
    val haptic = LocalHapticFeedback.current
    val now by rememberUpdatedState(shape to otherwise)
    return pointerInput(place) {
        detectTapGestures {
            if (!drag.pick(now.first, drag.down(place, it.y))) now.second() else if (!drag.isHolding) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
    }
}

/**
 * Chosen, [b] is taken by its pill at once: from [end] down by its end, which is pulled to make it longer or shorter, and from
 * above there to go to another time. A tap still goes to what is under it.
 */
@Composable
internal fun Modifier.grabs(drag: LineDrag, b: TimelineItem.Block, shape: LineShape, end: () -> Float, onAction: (TimelineAction) -> Unit): Modifier {
    val haptic = LocalHapticFeedback.current
    val now by rememberUpdatedState(Triple(b, shape, onAction))
    val from by rememberUpdatedState(end)
    return pointerInput(b.task.id) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val byItsEnd = down.position.y >= from()
            var over = 0f
            val first = awaitVerticalTouchSlopOrCancellation(down.id) { change, past ->
                // held long enough, it was lifted already
                if (byItsEnd || drag.held == null || drag.letGo) { change.consume(); over = past }
            } ?: return@awaitEachGesture
            if (byItsEnd) drag.stretch(now.first, now.second, down.position.y) else drag.lift(now.first, now.second, down.position.y)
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

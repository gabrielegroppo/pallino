package me.pallino.ui.timeline

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import me.pallino.logic.timeline.TimelineItem
import me.pallino.logic.timeline.runsBehind

/** The room under the row of [last] where what goes on after it ends. */
internal data class After(val last: Any)

/**
 * How the [line] of a day makes room where two are at once. Each keeps a row of its own, so the time they share takes as much
 * as both need; the pill of the one that began first goes on behind the others, down to where it really ends: inside
 * the pill of one of them, or after the last, in a room left for that.
 */
internal class LineShape(val line: List<TimelineItem>) {
    private val timed = line.filterIsInstance<TimelineItem.Timed>()
    private val over = runsBehind(timed)

    /** Those that go on behind others, the earliest first. */
    val behind: List<TimelineItem.Timed> = timed.filter { it in over }

    /** What each room [After] a row has: who ends in it, the first to end first, and how far down. */
    private val rooms: Map<Any, List<Pair<TimelineItem.Timed, Dp>>> = behind
        .filter { one -> over.getValue(one).last().let { it.minutes == null || it.endMinute < one.endMinute } }
        .groupBy { LineDrag.keyOf(over.getValue(it).last())!! }
        .mapValues { (last, ones) ->
            var minute = timed.first { LineDrag.keyOf(it) == last }.endMinute
            var down = 0.dp
            ones.sortedBy { it.endMinute }.map { one ->
                if (one.endMinute > minute) down += (one.endMinute - minute).dp.coerceIn(LeastAfter, MostAfter)
                minute = one.endMinute
                one to down
            }
        }

    fun goesBehind(item: TimelineItem.Timed) = item in over

    fun goesBehind(item: TimelineItem.Timed, other: TimelineItem.Timed) = over[item]?.contains(other) == true

    fun after(item: TimelineItem.Timed): List<Pair<TimelineItem.Timed, Dp>> = rooms[LineDrag.keyOf(item)].orEmpty()

    /** Who ends inside the pill of [item], and how far down it. */
    fun endsIn(item: TimelineItem.Timed): List<Pair<TimelineItem.Timed, Dp>> {
        val minutes = item.minutes ?: return emptyList()
        if (goesBehind(item)) return emptyList()
        return behind.filter { over.getValue(it).last() == item && it.endMinute <= item.endMinute }.map { it to pillOf(minutes) * ((it.endMinute - item.startMinute).toFloat() / minutes) }
    }

    /** Whether one goes on behind [item], or [item] behind others, further down than its row: the line itself isn't seen there. */
    fun goesOnUnder(item: TimelineItem.Timed): Boolean {
        val at = timed.indexOf(item)
        return behind.any { one ->
            val last = over.getValue(one).last()
            timed.indexOf(one) <= at && (at < timed.indexOf(last) || (last == item && one in after(item).map { it.first }))
        }
    }

    /** How much of the pill of [item] its own row has: all of it, or down to the first of those it goes on behind. */
    fun ownPill(item: TimelineItem.Timed): Dp =
        over[item]?.let { pillOf((it.first().startMinute - item.startMinute).coerceAtLeast(1)) } ?: pillOf(item.minutes)
}

private val LeastAfter = 32.dp
private val MostAfter = 72.dp

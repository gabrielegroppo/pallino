package me.pallino.logic.timeline

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What is on the line of a day, from [top] to [bottom] down it: it goes on from the minute [start] to [end]. What has no
 * length ends where it starts. Not [exact]: the time it is, which is no time to start at.
 */
data class LineRow(val top: Float, val start: Int, val bottom: Float = top, val end: Int = start, val exact: Boolean = true)

/**
 * Which minute of the day each place down its line is, for a task dragged along it. The line is no ruler: free time is
 * folded, a long task is cut short. So a place is read between the starts and the ends of the [rows] around it (the earliest
 * first), and what is left where two tasks meet starts there. Above them all and under them all a dp is a minute.
 */
class DayScale(rows: List<LineRow>) {
    private class Mark(val y: Float, val minute: Int, val exact: Boolean)

    private val marks = buildList {
        rows.forEachIndexed { i, r ->
            add(Mark(r.top, r.start, r.exact))
            // one that overlaps the next ends further down than that starts: only its start says where one is
            if (r.end > r.start && r.end <= (rows.getOrNull(i + 1)?.start ?: LAST)) add(Mark(r.bottom, r.end, true))
        }
    }

    /** Every five minutes; every quarter where the day is folded, and five would be less than a finger can choose. */
    fun minuteAt(y: Float): Int {
        marks.filter { it.exact && abs(it.y - y) < NEAR }.minByOrNull { abs(it.y - y) }?.let { return it.minute.coerceIn(0, LAST) }
        val above = marks.lastOrNull { it.y <= y }
        val below = marks.firstOrNull { it.y > y }
        val perDp = if (above == null || below == null) 1f else (below.minute - above.minute) / (below.y - above.y)
        val minute = when {
            above != null -> above.minute + (y - above.y) * perDp
            below != null -> below.minute - (below.y - y)
            else -> 0f
        }
        val step = if (perDp > FOLDED) 15 else STEP
        return ((minute / step).roundToInt() * step).coerceIn(0, LAST)
    }

    /** How far down the line the [minute] is: where what ends then ends, rather than where the next one starts. */
    fun placeOf(minute: Int): Float {
        val below = marks.indexOfFirst { it.minute >= minute }
        if (below < 0) return marks.lastOrNull()?.y ?: 0f
        val b = marks[below]
        val a = marks.getOrNull(below - 1)
        return if (a == null || b.minute == minute) b.y else a.y + (b.y - a.y) * (minute - a.minute) / (b.minute - a.minute)
    }

    companion object {
        /** A task is moved and made longer by five minutes at a time. */
        const val STEP = 5

        /** The last minute one can start at. */
        const val LAST = 24 * 60 - STEP

        private const val NEAR = 4f
        private const val FOLDED = 2f

        /** How long a task of [minutes] that starts at [start] is, taken [dp] longer or, below zero, shorter: a dp is a minute, till midnight. */
        fun lengthOf(minutes: Int?, start: Int, dp: Float): Int =
            ((((minutes ?: 0) + dp) / STEP).roundToInt() * STEP).coerceIn(STEP, maxOf(STEP, 24 * 60 - start))
    }
}

package me.pallino.logic.timeline

/**
 * The minutes of the day that each of the [timed], a task or an event, has in common with the others: none for one that has
 * its time for itself. What is a moment takes no time, and two tasks outside the selection are not the user's to sort out.
 */
fun sharedTime(timed: List<TimelineItem.Timed>): Map<TimelineItem.Timed, List<IntRange>> {
    val shared = LinkedHashMap<TimelineItem.Timed, List<IntRange>>()
    timed.forEachIndexed { i, one ->
        val both = timed.filterIndexed { j, other -> i != j && !(one.elsewhere && other.elsewhere) }
            .map { maxOf(one.startMinute, it.startMinute) until minOf(one.endMinute, it.endMinute) }
            .filterNot(IntRange::isEmpty)
        if (both.isNotEmpty()) shared[one] = both.sortedBy { it.first }.fold(emptyList()) { all, next ->
            val last = all.lastOrNull()
            // two others at once, or one right after the other, are one stretch
            if (last != null && next.first <= last.last + 1) all.dropLast(1).plusElement(last.first..maxOf(last.last, next.last)) else all.plusElement(next)
        }
    }
    return shared
}

private val TimelineItem.Timed.elsewhere get() = this is TimelineItem.Block && elsewhere

package me.pallino.logic.timeline

/** The minutes of the day from [from] to [to] that one has in common with the other, [with]. */
data class SharedTime(val with: TimelineItem.Timed, val from: Int, val to: Int)

/**
 * The time each of the [timed], a task or an event, has in common with the others: none for one that has its time for itself.
 * What is a moment takes no time, and two tasks outside the selection are not the user's to sort out.
 */
fun sharedTime(timed: List<TimelineItem.Timed>): Map<TimelineItem.Timed, List<SharedTime>> {
    val shared = LinkedHashMap<TimelineItem.Timed, List<SharedTime>>()
    timed.forEachIndexed { i, one ->
        timed.filterIndexed { j, other -> i != j && !(one.elsewhere && other.elsewhere) }
            .map { SharedTime(it, maxOf(one.startMinute, it.startMinute), minOf(one.endMinute, it.endMinute)) }
            .filter { it.from < it.to }
            .let { if (it.isNotEmpty()) shared[one] = it }
    }
    return shared
}

/** Those of the [timed] (by start) that begin while another above goes on, by that one: it goes on behind them. */
fun runsBehind(timed: List<TimelineItem.Timed>): Map<TimelineItem.Timed, List<TimelineItem.Timed>> = buildMap {
    timed.forEachIndexed { i, one ->
        timed.drop(i + 1).filter { it.startMinute < one.endMinute && !(one.elsewhere && it.elsewhere) }.let { if (it.isNotEmpty()) put(one, it) }
    }
}

private val TimelineItem.Timed.elsewhere get() = this is TimelineItem.Block && elsewhere

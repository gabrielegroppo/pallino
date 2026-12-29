package me.pallino.logic.timeline

import me.pallino.data.SpaceId
import me.pallino.data.Task
import me.pallino.data.calendar.CalendarEvent
import me.pallino.data.calendar.CalendarId
import me.pallino.data.tid
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class SharedTimeTest {
    private fun at(h: Int, m: Int = 0) = h * 60 + m
    private var n = 0
    private fun task(h: Int, m: Int, minutes: Int?, elsewhere: Boolean = false): TimelineItem.Block =
        TimelineItem.Block(Task(tid(++n), SpaceId("personal"), "Task $n"), LocalTime.of(h, m), minutes, elsewhere = elsewhere)

    /** What [one] shares, with whom and when. */
    private fun shared(one: TimelineItem.Timed, vararg all: TimelineItem.Timed) = sharedTime(all.toList())[one].orEmpty().map { Triple(all.indexOf(it.with), it.from, it.to) }

    @Test fun bothHaveTheTimeInCommonAndNotOneRightAfter() {
        val long = task(14, 30, 120)
        val short = task(15, 0, 30)
        val after = task(16, 30, 60)
        assertEquals(listOf(Triple(1, at(15), at(15, 30))), shared(long, long, short, after))
        assertEquals(listOf(Triple(0, at(15), at(15, 30))), shared(short, long, short, after))
        assertEquals(emptyList<Any>(), shared(after, long, short, after))
    }

    @Test fun eachOfThreeAtOnceIsSharedWith() {
        val a = task(9, 0, 180)
        val b = task(9, 30, 60)
        val c = task(10, 0, 60)
        assertEquals(listOf(Triple(1, at(9, 30), at(10, 30)), Triple(2, at(10), at(11))), shared(a, a, b, c))
        assertEquals(listOf(Triple(0, at(10), at(11)), Triple(1, at(10), at(10, 30))), shared(c, a, b, c))
    }

    @Test fun aMomentTakesNoTimeAndAnEventDoes() {
        val long = task(9, 0, 60)
        val moment = task(9, 30, null)
        val day = LocalDate.of(2026, 11, 25)
        val event = TimelineItem.Event(CalendarEvent("1", CalendarId("work"), "Seminar", day.atTime(9, 45), day.atTime(11, 0)), LocalTime.of(9, 45), 75)
        assertEquals(emptyList<Any>(), shared(moment, long, moment, event))
        assertEquals(listOf(Triple(2, at(9, 45), at(10))), shared(long, long, moment, event))
        // it goes on behind both, all the same
        assertEquals(mapOf(long to listOf(moment, event)), runsBehind(listOf(long, moment, event)))
    }

    @Test fun twoOutsideTheSelectionAreLeftAlone() {
        val here = task(9, 0, 60)
        val there = task(9, 30, 90, elsewhere = true)
        val too = task(10, 0, 60, elsewhere = true)
        assertEquals(emptyList<Any>(), shared(too, here, there, too))
        assertEquals(mapOf(here to listOf(there)), runsBehind(listOf(here, there, too)))
    }
}

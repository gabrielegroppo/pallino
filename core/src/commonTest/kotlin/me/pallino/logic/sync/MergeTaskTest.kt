package me.pallino.logic.sync

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What holds for any two changes; the cases are in contracts/merge.json, read by Android's tests and the web's. */
class MergeTaskTest {
    private val random = Random(20261230)
    private fun <T> any(vararg of: T): T = of[random.nextInt(of.size)]

    private fun version(repeat: String = any("", "Week 1")) = TaskVersion(
        space = any("s", "s", "s", "t"), project = any("", "p", "q"), note = any("", "n"), title = any("A", "B", "C"),
        desc = any("", "one", "one\ntwo"), due = any(if (repeat.isEmpty()) "" else "2027-01-10", "2027-01-10", "2027-01-11"), time = any("", "9:00 AM"),
        deadline = any("", "2027-02-01"), repeat = repeat, who = any("", "me", "Luca"), prio = any(1, 2, 4),
        tags = any(emptyList(), listOf("a"), listOf("a", "b"), listOf("c", "d", "e")), reminders = any(emptyList(), listOf("before 10")),
        done = any(false, true), habit = any("0", "1"),
    )

    @Test fun whoeverChangedNothingTakesTheOther() = repeat(500) {
        val base = version()
        val other = version()
        val fromThere = mergeTask(base, base, other, later = any(false, true), ask = any(false, true))
        assertEquals(other, fromThere.task)
        assertFalse(fromThere.differs)
        assertEquals(other, mergeTask(base, other, base, later = any(false, true), ask = any(false, true)).task)
    }

    @Test fun whatIsAskedIsTheAccountsUntilAnswered() = repeat(500) {
        val base = version()
        val mine = version()
        val theirs = version()
        val merged = mergeTask(base, mine, theirs, later = true, ask = true)
        for (field in merged.asked) when (field) {
            AskedField.Title -> assertEquals(theirs.title, merged.task.title)
            AskedField.Who -> assertEquals(theirs.who, merged.task.who)
            AskedField.Repeat -> assertEquals(theirs.repeat, merged.task.repeat)
            AskedField.Deadline -> assertEquals(theirs.deadline, merged.task.deadline)
            // but a task that repeats keeps a day
            AskedField.Day -> assertTrue(merged.task.due == theirs.due || (theirs.due.isEmpty() && merged.task.repeat.isNotEmpty()))
        }
        assertTrue(mergeTask(base, mine, theirs, later = true, ask = false).asked.isEmpty())
        assertTrue(merged.task.repeat.isEmpty() || merged.task.due.isNotEmpty())
        assertTrue(merged.task.tags.size <= 3)
    }

    /** Sent and answered, the result merges with itself: nothing is left to send. */
    @Test fun aMergeIsMergedOnce() = repeat(500) {
        val theirs = version()
        val merged = mergeTask(version(), version(), theirs, later = any(false, true), ask = true)
        val again = mergeTask(theirs, merged.task, theirs, later = true, ask = true)
        assertEquals(merged.task, again.task)
        assertEquals(merged.differs, again.differs)
        assertTrue(again.asked.isEmpty())
        assertFalse(mergeTask(theirs, merged.task, merged.task, later = true, ask = true).differs)
    }

    @Test fun oneThatDeletedItHearsOfAChangeAndNotOfARepair() {
        val base = TaskVersion(space = "s", project = "p", title = "A")
        assertFalse(changedSince(base, TaskVersion(space = "s", title = "A")))
        assertTrue(changedSince(base, TaskVersion(space = "s", project = "q", title = "A")))
        assertTrue(changedSince(base, TaskVersion(space = "s", project = "p", title = "A", done = true)))
    }
}

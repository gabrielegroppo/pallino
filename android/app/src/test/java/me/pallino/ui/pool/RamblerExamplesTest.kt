package me.pallino.ui.pool

import kotlinx.coroutines.test.runTest
import me.pallino.data.FakeSettingsRepository
import me.pallino.data.Reminder
import me.pallino.data.Task
import me.pallino.logic.pool.ReadSpokenTasks
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Who says one of the examples word for word gets what it promises, without AI too. */
class RamblerExamplesTest {
    // a Monday
    private val read = ReadSpokenTasks(FakeSettingsRepository(), null, Clock.fixed(Instant.parse("2026-11-02T10:00:00Z"), ZoneOffset.UTC))

    @Test fun eachIsReadWell() = runTest {
        // as it is written, and as a phone hears it
        for (examples in listOf(EXAMPLES, EXAMPLES.map { it.replace(",", "").replaceFirstChar(Char::lowercase) })) wellRead(examples.map { said -> read(said, emptyList(), emptyList(), rules = true).tasks.map { it.task } })
    }

    private fun wellRead(tasks: List<List<Task>>) {
        assertEquals(listOf(listOf("Call the dentist", "Buy milk"), listOf("Send the report"), listOf("Water the plants"), listOf("Call Anna")), tasks.map { t -> t.map { it.title.trim() } })
        assertEquals(LocalDate.of(2026, 11, 3) to "9:00 AM", tasks[0][0].run { day to time })
        assertEquals(LocalDate.of(2026, 11, 6) to 1, tasks[1][0].run { deadline to prio })
        assertEquals(true, tasks[2][0].recurrence != null)
        assertEquals(Triple(LocalDate.of(2026, 11, 7), "6:00 PM", listOf(Reminder.Before(30))), tasks[3][0].run { Triple(day, time, reminders) })
    }
}

package me.pallino.ui.tasks

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import me.pallino.data.ME
import me.pallino.data.Recurrence
import me.pallino.data.RepeatUnit
import me.pallino.data.SpaceId
import me.pallino.data.TaskId
import me.pallino.data.tasks.ConflictKind
import me.pallino.data.tasks.TaskConflict
import me.pallino.data.tasks.TaskPart
import me.pallino.ui.LocalToday
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** The question about a task two people changed: what it says, what its buttons ask for, and when it is there. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h900dp")
class TaskConflictDialogTest {
    @get:Rule val rule = createComposeRule()
    private val today = LocalDate.of(2027, 1, 4)
    private val report = TaskConflict(
        TaskId("report"), ConflictKind.Deadline, "Report", SpaceId("s"), "Anna",
        TaskPart.Deadline(today, ""), TaskPart.Deadline(today.plusDays(1), "5:00 PM"), TaskPart.Deadline(null, ""),
    )
    private val actions = mutableListOf<TaskConflictAction>()
    private val opened = mutableListOf<TaskId>()
    private var state by mutableStateOf(TaskConflictUiState())
    private var free by mutableStateOf(true)

    private fun show(vararg all: TaskConflict) {
        state = TaskConflictUiState(all.toList(), all.firstOrNull())
        rule.setContent { CompositionLocalProvider(LocalToday provides today) { TaskConflictAsked(state, free, { actions += it }) { opened += it } } }
    }

    @Test fun itSaysWhatEachPutAndTheButtonsChoose() {
        show(report, report.copy(kind = ConflictKind.Title))
        rule.onNodeWithText("Anna changed the deadline of “Report” while you were changing it too.").assertIsDisplayed()
        for (value in listOf("Today", "Tomorrow, 5:00 PM", "No deadline", "Until you choose, the task has Anna’s.", "1 more after this")) rule.onNodeWithText(value).assertExists()
        rule.onNodeWithText("Keep mine").performClick()
        rule.onNodeWithText("Use Anna’s").performClick()
        assertEquals(listOf(TaskConflictAction.Settled(report, mine = true), TaskConflictAction.Settled(report, mine = false)), actions)
        rule.onNodeWithText("Edit").performClick()
        assertEquals(TaskConflictAction.PutOff, actions.last())
        assertEquals(listOf(report.task), opened)
    }

    @Test fun aDeletionSaysWhereTheTaskIs() {
        show(TaskConflict(TaskId("bread"), ConflictKind.Gone, "Bread", SpaceId("s")))
        rule.onNodeWithText("“Bread” was deleted by someone else while you were changing it. It is in the trash, as you changed it.").assertIsDisplayed()
        rule.onNodeWithText("Not now").performClick()
        rule.onNodeWithText("Put it back").performClick()
        rule.onNodeWithText("Leave it deleted").performClick()
        assertEquals(listOf(TaskConflictAction.PutOff, true, false), actions.map { if (it is TaskConflictAction.Settled) it.mine else it })
    }

    @Test fun itWaitsWhileTheAppHasSomethingElseToShow() {
        free = false
        show(report)
        rule.onNodeWithText("Conflicting change").assertDoesNotExist()
        free = true
        rule.onNodeWithText("Conflicting change").assertIsDisplayed()
        state = TaskConflictUiState(listOf(report))
        rule.onNodeWithText("Conflicting change").assertDoesNotExist()
    }

    @Test fun whatIsThereIsReadAsOnTheTasksPage() {
        fun said(part: TaskPart?) = partLabel(part, today, hours24 = true)
        assertEquals(listOf("Untitled", "Report"), listOf(said(TaskPart.Title("")), said(TaskPart.Title("Report"))))
        assertEquals(listOf("No date", "Today, 17:00", "9:00"), listOf(said(TaskPart.Day(null, "")), said(TaskPart.Day(today, "5:00 PM")), said(TaskPart.Day(null, "9:00 AM"))))
        assertEquals(listOf("Doesn’t repeat", "Every 2 weeks"), listOf(said(TaskPart.Repeat(null)), said(TaskPart.Repeat(Recurrence(RepeatUnit.Week, 2)))))
        assertEquals(listOf("Nobody", "Me", "Anna"), listOf(said(TaskPart.Who("")), said(TaskPart.Who(ME)), said(TaskPart.Who("Anna"))))
        assertEquals("Use theirs", conflictAnswers(report.copy(by = "")).second)
        assertEquals("Someone else changed the date of “Report” while you were changing it too.", conflictStory(report.copy(kind = ConflictKind.Day, by = "")))
        assertEquals("2 changes made by two people wait for you to choose what stays.", conflictsWaiting(2))
    }
}

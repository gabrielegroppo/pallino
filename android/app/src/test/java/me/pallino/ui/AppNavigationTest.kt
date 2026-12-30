package me.pallino.ui

import me.pallino.data.NoteId
import me.pallino.data.TaskId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

/** Back from a note's or a task's page goes the way it was opened, once for each step. */
class AppNavigationTest {
    private val nav = AppNavigation()

    private fun at() = listOf(nav.screen, if (nav.screen == Screen.Note) nav.openNote else nav.openTask)

    @Test fun backFromANoteGoesToThePool() {
        nav.showNote(NoteId("n"), edit = true)
        assertEquals(listOf(Screen.Note, NoteId("n")), at())
        assertEquals(true, nav.noteStartEditing)
        nav.backFromNote()
        assertEquals(Screen.Pool, nav.screen)
    }

    @Test fun backFromATaskReachedFromANoteGoesToTheNoteAndThenOut() {
        nav.showNote(NoteId("n"), edit = true)
        nav.showTask(Screen.Note, TaskId("t"))
        nav.backFromTask()
        assertEquals(listOf(Screen.Note, NoteId("n")), at())
        // written already: it comes back as it is, not as a new one
        assertEquals(false, nav.noteStartEditing)
        nav.backFromNote()
        assertEquals(Screen.Pool, nav.screen)
    }

    @Test fun backFromATaskOfFocusGoesToFocus() {
        nav.showTask(Screen.Focus, TaskId("t"))
        nav.backFromTask()
        assertEquals(Screen.Focus, nav.screen)
    }

    @Test fun aSubtaskOpenedOnTheWayIsWalkedBackBeforeTheNote() {
        nav.showNote(NoteId("n"))
        nav.showTask(Screen.Note, TaskId("t"))
        nav.taskTrail.add(nav.openTask)
        nav.openTask = TaskId("sub")
        nav.backFromTask()
        assertEquals(listOf(Screen.Task, TaskId("t")), at())
        nav.backFromTask()
        assertEquals(listOf(Screen.Note, NoteId("n")), at())
    }

    @Test fun aTaskOpenedAnewForgetsTheStepsOfTheOneBefore() {
        nav.showTask(Screen.Pool, TaskId("t"))
        nav.taskTrail.add(nav.openTask)
        nav.openTask = TaskId("sub")
        // a reminder tapped meanwhile
        nav.showTask(Screen.Pool, TaskId("u"))
        nav.backFromTask()
        assertEquals(Screen.Pool, nav.screen)
    }

    @Test fun aSecondBackForTheSameStepDoesNothing() {
        nav.showNote(NoteId("n"))
        nav.showTask(Screen.Note, TaskId("t"))
        nav.backFromTask()
        nav.backFromTask() // the task's page, closing, asks again
        assertEquals(listOf(Screen.Note, NoteId("n")), at())
        nav.backFromNote()
        nav.backFromNote()
        assertEquals(Screen.Pool, nav.screen)
    }

    @Test fun backFromATaskAnotherAppOpenedLeavesPallino() {
        nav.showTask(Screen.Pool, TaskId("t"), outside = true)
        assertTrue(nav.backLeaves)
        // a subtask opened from there is walked back first
        nav.taskTrail.add(nav.openTask)
        nav.openTask = TaskId("sub")
        assertFalse(nav.backLeaves)
        nav.backFromTask()
        assertEquals(listOf(Screen.Task, TaskId("t")), at())
        assertTrue(nav.backLeaves)
        // deleted there: its page goes, and what is under it has the way back from that
        nav.backFromTask()
        assertEquals(Screen.Pool, nav.screen)
        assertFalse(nav.backLeaves)
        // one opened from here afterwards is as any other
        nav.showTask(Screen.Pool, TaskId("u"))
        assertFalse(nav.backLeaves)
    }
}

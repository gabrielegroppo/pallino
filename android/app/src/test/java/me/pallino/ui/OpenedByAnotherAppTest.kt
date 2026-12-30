package me.pallino.ui

import android.content.Intent
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import me.pallino.MainActivity
import me.pallino.PallinoApp
import me.pallino.data.Task
import me.pallino.data.sid
import me.pallino.data.store
import me.pallino.data.tid
import me.pallino.ui.pool.onPool
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A task opened by another app, in the real one: its page, and Back to where one was. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp")
class OpenedByAnotherAppTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<PallinoApp>()

    private fun asked(id: String) = Intent("me.pallino.action.OPEN_TASK").setClass(app, MainActivity::class.java).putExtra("me.pallino.extra.TASK_ID", id)
    private fun onTask(title: String) = rule.waitUntil(10_000) {
        rule.onAllNodes(hasContentDescription("Edit task")).fetchSemanticsNodes().isNotEmpty() && rule.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty()
    }
    /** Back; true if it left the app. */
    private fun ActivityScenario<MainActivity>.back(): Boolean {
        var left = false
        onActivity { it.onBackPressedDispatcher.onBackPressed(); left = it.isFinishing }
        rule.waitForIdle()
        onActivity { left = left || it.isFinishing }
        return left
    }

    @Test fun backGoesToTheAppThatAsked() {
        app.store.firstName = "Ada"
        val task = app.store.addTask(Task(tid(0), sid(0), "Buy milk"))
        ActivityScenario.launch<MainActivity>(asked(task.id.value)).use {
            onTask("Buy milk")
            assertTrue(it.back())
        }
    }

    @Test fun aSubtaskIsWalkedBackFirst() {
        app.store.firstName = "Ada"
        val task = app.store.addTask(Task(tid(0), sid(0), "Shopping"))
        app.store.addTask(Task(tid(0), sid(0), "Buy milk", parentId = task.id))
        ActivityScenario.launch<MainActivity>(asked(task.id.value)).use {
            onTask("Shopping")
            rule.onNode(hasText("Buy milk")).performClick()
            rule.waitForIdle()
            assertFalse(it.back())
            onTask("Shopping")
            assertTrue(it.back())
        }
    }

    /** Undo is on Pallino's page: leaving at once would take it away. */
    @Test fun deletedThereItsPageGivesWayToTheList() {
        app.store.firstName = "Ada"
        val task = app.store.addTask(Task(tid(0), sid(0), "Buy milk"))
        ActivityScenario.launch<MainActivity>(asked(task.id.value)).use {
            onTask("Buy milk")
            rule.onNodeWithContentDescription("Delete task").performClick()
            rule.onPool()
            rule.waitUntil(10_000) { rule.onAllNodesWithText("Undo").fetchSemanticsNodes().isNotEmpty() }
        }
    }

    /** The app is there to use, and says why it isn't on the task. */
    @Test fun aTaskThatIsntHereIsSaid() {
        app.store.firstName = "Ada"
        ActivityScenario.launch<MainActivity>(asked("3f2b8c1e-5d47-4a90-9c36-0e1f2a3b4c5d")).use {
            rule.waitUntil(10_000) { rule.onAllNodesWithText("That task isn’t here. Sign in to Pallino Cloud to find it").fetchSemanticsNodes().isNotEmpty() }
            rule.onPool()
            assertTrue(it.back())
        }
    }
}

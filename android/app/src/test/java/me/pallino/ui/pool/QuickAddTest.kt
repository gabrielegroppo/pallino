package me.pallino.ui.pool

import android.content.Intent
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import me.pallino.MainActivity
import me.pallino.NewTask
import me.pallino.PallinoApp
import me.pallino.QuickAddActivity
import me.pallino.data.store
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The sheet for a task over another app, as the launcher's shortcut and the widget open it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h900dp")
class QuickAddTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<PallinoApp>()
    private val line get() = rule.onNodeWithContentDescription(FIELD)

    private fun launch() = ActivityScenario.launch<QuickAddActivity>(NewTask.intent(app))
    private fun ready() = rule.waitUntil(10_000) { rule.onAllNodes(hasContentDescription(FIELD) and isFocused()).fetchSemanticsNodes().isNotEmpty() }
    private fun ActivityScenario<QuickAddActivity>.finishing(): Boolean {
        var it = false
        onActivity { a -> it = a.isFinishing }
        return it
    }
    private fun titles() = app.store.tasks.map { it.title }
    // nothing of the page is asked for here, so the main thread is given its turn by hand
    private fun added(title: String) = rule.waitUntil(10_000) { rule.waitForIdle(); title in titles() }

    @Test fun tasksAreWrittenOneAfterAnotherAndNothingElseIsThere() {
        app.store.firstName = "Ada"
        launch().use { sheet ->
            ready()
            line.performTextInput("Buy milk tomorrow")
            line.performImeAction()
            added("Buy milk")
            // still there, for the next
            line.assertIsFocused()
            line.performTextInput("Call the plumber")
            line.performImeAction()
            added("Call the plumber")
            assertTrue(!sheet.finishing())
            assertEquals(0, rule.onAllNodes(hasContentDescription("Search")).fetchSemanticsNodes().size)
            // a tap outside is where one was
            rule.onNodeWithContentDescription("Close the new task").performClick()
            rule.waitForIdle()
            assertTrue(sheet.finishing())
        }
        assertEquals(1, titles().count { it == "Buy milk" })
    }

    @Test fun backLeavesItToo() {
        app.store.firstName = "Ada"
        launch().use { sheet ->
            ready()
            sheet.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            assertTrue(sheet.finishing())
        }
    }

    @Test fun aTaskHalfWrittenIsThereOnTheNextOne() {
        app.store.firstName = "Ada"
        val drafts = app.container.drafts!!
        launch().use { sheet ->
            ready()
            line.performTextInput("Buy milk tom")
            rule.waitForIdle()
            sheet.moveToState(Lifecycle.State.CREATED)
            rule.waitUntil(10_000) { rule.waitForIdle(); runBlocking { drafts.read() }?.task == "Buy milk tom" }
        }
        launch().use {
            rule.waitUntil(10_000) { rule.onAllNodes(hasContentDescription(FIELD) and hasText("Buy milk tom")).fetchSemanticsNodes().isNotEmpty() }
            rule.waitUntil(10_000) { rule.waitForIdle(); runBlocking { drafts.read() } == null }
        }
        assertTrue(titles().none { "milk" in it })
    }

    /** Turned on its side, the words stay, and are nobody's to find again. */
    @Test fun turningThePhoneKeepsTheWords() {
        app.store.firstName = "Ada"
        launch().use { sheet ->
            ready()
            line.performTextInput("Buy milk tom")
            rule.waitForIdle()
            sheet.recreate()
            rule.waitUntil(10_000) { rule.onAllNodes(hasContentDescription(FIELD) and hasText("Buy milk tom")).fetchSemanticsNodes().isNotEmpty() }
            assertNull(runBlocking { app.container.drafts!!.read() })
        }
    }

    /** Before the welcome there is no space to add to: the app opens, and asks who it is. */
    @Test fun whoHasntSaidTheirNameGoesToTheApp() {
        launch().use { sheet ->
            rule.waitUntil(10_000) { sheet.state == Lifecycle.State.DESTROYED || sheet.finishing() }
            val opened: Intent = shadowOf(app).nextStartedActivity
            assertEquals(MainActivity::class.java.name, opened.component?.className)
            assertTrue(NewTask.isIn(opened))
        }
    }

    private companion object {
        const val FIELD = "The new task"
    }
}

package me.pallino.ui.profile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import me.pallino.data.TestData
import me.pallino.data.settings.TaskListLook
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h900dp")
class TaskListLookCardTest {
    @get:Rule val rule = createComposeRule()

    private fun says(label: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, label)

    @Test fun theSliderStopsOnEachLookAndChoosesItWhenLetGo() {
        val picked = mutableListOf<TaskListLook>()
        var look by mutableStateOf(TaskListLook.Default)
        rule.setContent { TaskListLookCard(look) { picked += it; look = it } }
        val slider = rule.onNodeWithContentDescription("Task list")
        slider.assert(says("Both"))
        slider.performTouchInput { down(percentOffset(0.95f, 0.5f)); repeat(9) { moveBy(percentOffset(-0.05f, 0f)) } }
        slider.assert(says("Sections"))
        assertEquals(emptyList<TaskListLook>(), picked) // the finger is still on it
        slider.performTouchInput { up() }
        rule.runOnIdle { assertEquals(listOf(TaskListLook.Sections), picked) }
        // as TalkBack moves it
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        slider.assert(says("Cards"))
        rule.runOnIdle { assertEquals(listOf(TaskListLook.Sections, TaskListLook.Cards), picked) }
    }

    @Test fun whatIsChosenIsKept() = runBlocking {
        val settings = TestData().container.settings
        assertEquals(TaskListLook.Both, settings.observeSettings().first().taskListLook)
        TaskListLook.entries.forEach { look ->
            settings.updateSettings { it.copy(taskListLook = look) }
            assertEquals(look, settings.observeSettings().first().taskListLook)
            assertEquals(look, TaskListLook.read(look.key))
        }
        // one from a later version, or none yet
        assertEquals(TaskListLook.Both, TaskListLook.read("grid"))
        assertEquals(TaskListLook.Both, TaskListLook.read(null))
    }
}

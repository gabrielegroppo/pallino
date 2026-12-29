package me.pallino.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import me.pallino.data.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The address in a task's description opens from the task's page: a task made from a GitHub issue leads to it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h900dp")
class TaskLinkRowTest {
    @get:Rule val rule = createComposeRule()
    private val opened = mutableListOf<String>()

    private fun show(description: String) {
        val data = TestData()
        val task = data.store.addTask(Task(tid(0), sid(0), "Fix the login", desc = description))
        rule.setContent {
            CompositionLocalProvider(LocalUriHandler provides object : UriHandler { override fun openUri(uri: String) { opened += uri } }) {
                TaskScreen(data, task.id, Toaster(), onBack = {})
            }
        }
        rule.waitUntil(3_000) { runCatching { rule.onNodeWithText("Fix the login").assertExists() }.isSuccess }
    }

    @Test fun anIssuesAddressIsALinkAndNothingElse() {
        show("https://github.com/acme/app/issues/12")
        rule.onNodeWithText("https://github.com/acme/app/issues/12").assertDoesNotExist()
        rule.onNodeWithText("github.com/acme/app/issues/12").performClick()
        assertEquals(listOf("https://github.com/acme/app/issues/12"), opened)
    }

    @Test fun amongWordsTheWordsStayToo() {
        show("Tickets at https://example.com/t.")
        rule.onNodeWithText("Tickets at https://example.com/t.").assertExists()
        rule.onNodeWithText("example.com/t").performClick()
        assertEquals(listOf("https://example.com/t"), opened)
    }
}

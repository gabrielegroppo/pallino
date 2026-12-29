package me.pallino.ui.pool

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasContentDescriptionExactly
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe

/** The whole app is on the pool, where it opens. */
internal fun ComposeTestRule.onPool() = waitUntil(10_000) { onAllNodes(hasContentDescriptionExactly("Search") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }

/** The line of the page, which the lens in the bar opens unless it is there. */
internal fun ComposeTestRule.poolLine(label: String = LINE): SemanticsNodeInteraction {
    waitForIdle()
    if (onAllNodes(hasContentDescription(label) and hasSetTextAction()).fetchSemanticsNodes().isEmpty()) {
        onPool()
        onNodeWithContentDescription("Search").performClick()
        waitForIdle()
    }
    return onNodeWithContentDescription(label)
}

/** From the pool to [page]: "Timeline", with its button at the top; "Notes", beside the tasks; "Profile and settings", from the user's page. */
internal fun ComposeTestRule.goFromPool(page: String) {
    onPool()
    if (page == "Timeline") {
        onNode(hasContentDescriptionExactly("Timeline") and hasClickAction()).performClick()
        return onPage(page)
    }
    if (page == "Notes") {
        onNode(isRoot()).performTouchInput { swipe(Offset(width * 0.8f, height * 0.75f), Offset(width * 0.05f, height * 0.75f), 250) }
        return onPage(page)
    }
    onNodeWithContentDescription("Profile").performClick()
    waitUntil(10_000) { onAllNodesWithText("Profile and settings").fetchSemanticsNodes().isNotEmpty() }
    waitForIdle() // the page has come all the way
    onNodeWithText("Profile and settings").performScrollTo().performClick()
}

/** One is on [page], as its title says; what is left of another is out of sight. */
internal fun ComposeTestRule.onPage(page: String) {
    fun inSight(p: String) = onAllNodes(hasText(p) and isHeading()).fetchSemanticsNodes().any { it.boundsInRoot.width > 0f }
    waitUntil(10_000) { listOf("Timeline", "Tasks", "Notes").all { p -> inSight(p) == (p == page) } }
    waitForIdle()
}

/** The pool's line has the cursor, ready to write. */
internal fun ComposeTestRule.onPoolLine() {
    waitUntil(10_000) { onAllNodes(hasContentDescription(LINE) and hasSetTextAction() and isFocused()).fetchSemanticsNodes().isNotEmpty() }
    onNodeWithContentDescription(LINE).assertIsFocused()
}

/** What is on the line made a task: its button opens the sheet, which adds it and is closed. */
internal fun ComposeTestRule.addFromLine() {
    waitUntil(10_000) { onAllNodes(hasContentDescription("Make it a task")).fetchSemanticsNodes().isNotEmpty() }
    onNodeWithContentDescription("Make it a task").performClick()
    waitForIdle()
    onNodeWithContentDescription("Add task").performClick()
    waitForIdle()
    onNodeWithContentDescription("Close the new task").performClick()
    waitForIdle()
}

internal const val LINE = "Find anything, or write a task"

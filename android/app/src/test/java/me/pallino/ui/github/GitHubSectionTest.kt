package me.pallino.ui.github

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import me.pallino.data.Project
import me.pallino.data.ProjectId
import me.pallino.data.Space
import me.pallino.data.SpaceId
import me.pallino.data.github.FakeGitHubRepository
import me.pallino.data.github.GitHubConnection
import me.pallino.data.github.GitHubPlace
import me.pallino.data.github.GitHubProblem
import me.pallino.data.github.GitHubState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h900dp")
class GitHubSectionTest {
    @get:Rule val rule = createComposeRule()

    private val now = Instant.parse("2026-12-29T10:00:00Z")
    private val casa = Space("Casa", id = SpaceId("casa"))
    private val lavoro = Space("Lavoro", id = SpaceId("lavoro"))
    private val app = Project(ProjectId("app"), casa.id, "App")
    private val place = GitHubPlace(casa.id)
    private val empty = GitHubUiState(isOffered = true, isLoading = false, place = place, spaces = listOf(casa, lavoro), projects = listOf(app), now = now)
    private val active = GitHubConnection(GitHubState.Active, login = "ada", place = place, installed = true, installUrl = FakeGitHubRepository.INSTALL, issues = 2, syncedAt = now)
    private val sent = mutableListOf<GitHubAction>()
    private val opened = mutableListOf<String>()

    private fun show(state: GitHubUiState) = rule.setContent {
        CompositionLocalProvider(LocalUriHandler provides object : UriHandler { override fun openUri(uri: String) { opened += uri } }) {
            Column(Modifier.verticalScroll(rememberScrollState())) { GitHubSection(state) { sent += it } }
        }
    }

    @Test fun aServerWithoutGitHubShowsNothingOfIt() {
        show(empty.copy(isOffered = false))
        rule.onNodeWithText("GitHub").assertDoesNotExist()
        rule.onNodeWithText("Connect GitHub").assertDoesNotExist()
    }

    @Test fun whereIssuesGoIsChosenBeforeConnecting() {
        show(empty)
        rule.onNodeWithContentDescription("New issues go to: Casa, selected").assertExists()
        rule.onNodeWithContentDescription("New issues go to: Lavoro").performClick()
        rule.onNodeWithContentDescription("Project: None, selected").assertExists()
        rule.onNodeWithContentDescription("Project: App").performClick()
        rule.onNodeWithText("Connect GitHub").performClick()
        assertEquals(listOf(GitHubAction.SpaceChosen(lavoro.id), GitHubAction.ProjectChosen(app.id), GitHubAction.Connect), sent)
    }

    @Test fun withoutASpaceForThemThereIsNothingToConnect() {
        show(empty.copy(place = null, spaces = emptyList(), projects = emptyList()))
        rule.onNodeWithText("Issues go to a space on your account with nobody else in it, and there is none yet.").assertExists()
        rule.onNodeWithText("Connect GitHub").assertDoesNotExist()
    }

    @Test fun theCodeGoesWithTheUserToGitHub() {
        show(empty.copy(connection = GitHubConnection(GitHubState.Pending, code = FakeGitHubRepository.CODE, place = place)))
        rule.onNodeWithText("WDJB-MJHT").assertExists()
        rule.onNodeWithText("Copy and open GitHub").performClick()
        assertEquals(listOf("https://github.com/login/device"), opened)
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(listOf<GitHubAction>(GitHubAction.Disconnect), sent)
    }

    @Test fun aConnectionWithoutRepositoriesAsksForThem() {
        show(empty.copy(connection = active.copy(installed = false)))
        rule.onNodeWithText("Choose repositories").performClick()
        assertEquals(listOf(FakeGitHubRepository.INSTALL), opened)
        rule.onNodeWithText("Repositories").assertDoesNotExist()
    }

    @Test fun aWorkingConnectionSaysHowItIsAndEndsAfterConfirming() {
        show(empty.copy(connection = active))
        rule.onNodeWithText("Connected as @ada").assertExists()
        rule.onNodeWithText("2 issues to do · Looked just now").assertExists()
        rule.onNodeWithText("Look now").assertIsEnabled().performClick()
        rule.onNodeWithText("Disconnect…").performClick()
        assertEquals(listOf<GitHubAction>(GitHubAction.Look), sent)
        rule.onNodeWithText("Disconnect").performClick()
        assertEquals(listOf(GitHubAction.Look, GitHubAction.Disconnect), sent)
    }

    @Test fun whileItLooksItSaysSo() {
        show(empty.copy(connection = active, isLooking = true))
        rule.onNodeWithText("Looking at your issues…").assertExists()
        rule.onNodeWithText("Look now").assertIsNotEnabled()
    }

    @Test fun anEndedConnectionSaysWhyAndCanBeMadeAgain() {
        show(empty.copy(connection = GitHubConnection(GitHubState.Ended, GitHubProblem.CodeExpired, place = place)))
        rule.onNodeWithText("The code expired before it was typed on GitHub").assertExists()
        rule.onNodeWithText("Connect again").performClick()
        assertEquals(listOf<GitHubAction>(GitHubAction.Connect), sent)
    }

    @Test fun newIssuesWithNowhereToGoAreSaid() {
        show(empty.copy(connection = active.copy(place = null), place = null, projects = emptyList()))
        rule.onNodeWithText("New issues have nowhere to go: they need a space with nobody else in it").assertExists()
        rule.onNodeWithContentDescription("New issues go to: Casa").performClick()
        assertEquals(listOf<GitHubAction>(GitHubAction.SpaceChosen(casa.id)), sent)
    }

    @Test fun aConnectionThatCouldNotBeReadIsTriedAgain() {
        show(empty.copy(isUnread = true, problem = "The server can't be reached"))
        rule.onNodeWithText("The server can't be reached").assertExists()
        rule.onNodeWithText("Connect GitHub").assertDoesNotExist()
        rule.onNodeWithText("Try again").performClick()
        assertEquals(listOf<GitHubAction>(GitHubAction.Reload), sent)
    }
}

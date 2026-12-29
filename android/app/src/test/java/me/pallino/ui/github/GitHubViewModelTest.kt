package me.pallino.ui.github

import androidx.lifecycle.ViewModelStore
import me.pallino.data.FakeProjectRepository
import me.pallino.data.FakeSpaceRepository
import me.pallino.data.Project
import me.pallino.data.ProjectId
import me.pallino.data.Space
import me.pallino.data.SpaceId
import me.pallino.data.account.CloudError
import me.pallino.data.github.FakeGitHubRepository
import me.pallino.data.github.GitHubConnection
import me.pallino.data.github.GitHubPlace
import me.pallino.data.github.GitHubProblem
import me.pallino.data.github.GitHubRefusal
import me.pallino.data.github.GitHubResult
import me.pallino.data.github.GitHubState
import me.pallino.ui.common.Messages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class GitHubViewModelTest {
    private val models = ViewModelStore()
    @Before fun setMain() { Dispatchers.setMain(StandardTestDispatcher()) }
    @After fun cleanUp() { models.clear(); Dispatchers.resetMain() }

    private val now = Instant.parse("2026-12-29T10:00:00Z")
    private val shared = Space("Family", id = SpaceId("family"))
    private val casa = Space("Casa", id = SpaceId("casa"))
    private val lavoro = Space("Lavoro", id = SpaceId("lavoro"))
    private val app = Project(ProjectId("app"), lavoro.id, "App")
    private val gitHub = FakeGitHubRepository().apply { spaces.value = setOf(casa.id, lavoro.id) }
    private val active = GitHubConnection(GitHubState.Active, login = "ada", place = GitHubPlace(casa.id), installed = true, issues = 2, syncedAt = now)
    private lateinit var messages: Messages

    private fun TestScope.model(): GitHubViewModel {
        messages = Messages(backgroundScope)
        val model = GitHubViewModel(gitHub, FakeSpaceRepository(listOf(shared, casa, lavoro)), FakeProjectRepository(listOf(app)), messages, backgroundScope,
            Clock.fixed(now, ZoneOffset.UTC))
        models.put("github", model)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.uiState.collect {} }
        runCurrent()
        act(model, GitHubAction.Resumed)
        return model
    }

    /** The page is left at the end: in front, it would ask the server again for as long as the test's clock runs. */
    private fun test(body: suspend TestScope.() -> Unit) = runTest { try { body() } finally { models.clear() } }

    /** [actions] one after the other, each seen in the state before the next. */
    private fun TestScope.act(model: GitHubViewModel, vararg actions: GitHubAction) = actions.forEach {
        model.onAction(it)
        runCurrent()
    }

    /** [times] turns of asking the server again. */
    private fun TestScope.wait(times: Int = 1) { advanceTimeBy(3_000L * times); runCurrent() }

    @Test fun nothingIsAskedOfAServerThatCannot() = test {
        gitHub.offered.value = false
        assertFalse(model().uiState.value.isOffered)
        wait(3)
        assertTrue(gitHub.calls.isEmpty())
    }

    @Test fun beforeConnectingTheFirstSpaceOfOnesOwnIsOfferedAndAnotherCanBeChosen() = test {
        val model = model()
        val first = model.uiState.value
        assertFalse(first.isLoading)
        assertEquals(listOf(casa, lavoro), first.spaces)
        assertEquals(GitHubPlace(casa.id), first.place)
        assertTrue(first.projects.isEmpty())
        act(model, GitHubAction.SpaceChosen(lavoro.id), GitHubAction.ProjectChosen(app.id))
        assertEquals(GitHubPlace(lavoro.id, app.id), model.uiState.value.place)
        assertEquals(listOf(app), model.uiState.value.projects)
        // nothing was sent for it
        assertEquals(listOf("connection"), gitHub.calls)
        act(model, GitHubAction.Connect)
        assertEquals("connect lavoro app", gitHub.calls.last())
        assertEquals(FakeGitHubRepository.CODE, model.uiState.value.code)
        assertFalse(model.uiState.value.isWorking)
    }

    @Test fun withNoSpaceOfOnesOwnThereIsNowhereToConnect() = test {
        gitHub.spaces.value = emptySet()
        val model = model()
        assertNull(model.uiState.value.place)
        act(model, GitHubAction.Connect)
        assertEquals(listOf("connection"), gitHub.calls)
    }

    @Test fun theCodeTypedOnGitHubConnectsAndTheFirstLookIsWaitedFor() = test {
        val model = model()
        act(model, GitHubAction.Connect)
        wait()
        assertEquals(FakeGitHubRepository.CODE, model.uiState.value.code)
        gitHub.connection = active.copy(issues = 0, syncedAt = null)
        wait()
        assertTrue(model.uiState.value.isConnected)
        assertTrue(model.uiState.value.isLooking)
        assertEquals("Connected to GitHub as @ada", messages.current.value?.text)
        gitHub.connection = active
        wait()
        assertFalse(model.uiState.value.isLooking)
        assertEquals(2, model.uiState.value.connection?.issues)
        // and then the server is left alone
        val asked = gitHub.calls.size
        wait(5)
        assertEquals(asked, gitHub.calls.size)
    }

    @Test fun theServerIsAskedOnlyWhileThePageIsInFront() = test {
        val model = model()
        act(model, GitHubAction.Connect, GitHubAction.Paused)
        val asked = gitHub.calls.size
        wait(10)
        assertEquals(asked, gitHub.calls.size)
        // back from the browser: at once
        gitHub.connection = active
        act(model, GitHubAction.Resumed)
        assertTrue(model.uiState.value.isConnected)
    }

    @Test fun backFromChoosingTheRepositoriesItLooksAgain() = test {
        gitHub.connection = active.copy(installed = false)
        val model = model()
        act(model, GitHubAction.Paused, GitHubAction.Resumed)
        assertEquals("look", gitHub.calls.last())
        assertTrue(model.uiState.value.isLooking)
    }

    @Test fun aLookEndsWhenTheServerHasLookedAndNotBefore() = test {
        gitHub.connection = active
        val model = model()
        act(model, GitHubAction.Look)
        assertTrue(model.uiState.value.isLooking)
        wait(2)
        assertTrue(model.uiState.value.isLooking)
        gitHub.connection = active.copy(issues = 5, syncedAt = now.plusSeconds(6))
        wait()
        assertFalse(model.uiState.value.isLooking)
        assertEquals(5, model.uiState.value.connection?.issues)
    }

    @Test fun aLookThatGetsNowhereIsNotWaitedForForever() = test {
        gitHub.connection = active
        val model = model()
        act(model, GitHubAction.Look)
        wait(20)
        assertFalse(model.uiState.value.isLooking)
        // already in trouble, less; without a network too
        gitHub.connection = active.copy(problem = GitHubProblem.Unreachable)
        act(model, GitHubAction.Reload, GitHubAction.Look)
        wait(4)
        assertTrue(model.uiState.value.isLooking)
        gitHub.failure = GitHubResult.Failed(CloudError.Unreachable)
        wait()
        assertFalse(model.uiState.value.isLooking)
        assertNull(model.uiState.value.problem)
        assertTrue(model.uiState.value.isConnected)
    }

    @Test fun onceConnectedAnotherPlaceIsSentAtOnce() = test {
        gitHub.connection = active
        val model = model()
        act(model, GitHubAction.SpaceChosen(casa.id))
        assertTrue(gitHub.calls.none { it.startsWith("move") })
        act(model, GitHubAction.SpaceChosen(lavoro.id))
        assertEquals("move lavoro null", gitHub.calls.last())
        assertEquals(GitHubPlace(lavoro.id), model.uiState.value.place)
        gitHub.failure = GitHubResult.Refused(GitHubRefusal.SpaceShared)
        act(model, GitHubAction.SpaceChosen(casa.id))
        assertEquals("Issues go only to a space with nobody else in it", model.uiState.value.problem)
        assertEquals(GitHubPlace(lavoro.id), model.uiState.value.place)
    }

    @Test fun whereIssuesGoStaysWhenSomebodyJoinsTheSpace() = test {
        gitHub.connection = active
        gitHub.spaces.value = setOf(lavoro.id)
        val state = model().uiState.value
        assertEquals(GitHubPlace(casa.id), state.place)
        assertEquals(listOf(casa, lavoro), state.spaces)
    }

    @Test fun disconnectingIsSaidAndGivingUpACodeIsNot() = test {
        val model = model()
        act(model, GitHubAction.Connect, GitHubAction.Disconnect)
        assertNull(model.uiState.value.connection)
        assertNull(messages.current.value)
        gitHub.connection = active
        act(model, GitHubAction.Reload, GitHubAction.Disconnect)
        assertNull(model.uiState.value.connection)
        assertEquals("GitHub disconnected", messages.current.value?.text)
    }

    @Test fun aConnectionThatCannotBeReadIsTriedAgain() = test {
        gitHub.failure = GitHubResult.Failed(CloudError.Unreachable)
        gitHub.connection = active
        val model = model()
        assertTrue(model.uiState.value.isUnread)
        assertEquals("The server can't be reached", model.uiState.value.problem)
        gitHub.failure = null
        act(model, GitHubAction.Reload)
        assertFalse(model.uiState.value.isUnread)
        assertNull(model.uiState.value.problem)
        assertTrue(model.uiState.value.isConnected)
    }
}

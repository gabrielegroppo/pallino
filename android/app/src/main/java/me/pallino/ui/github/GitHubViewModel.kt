package me.pallino.ui.github

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import me.pallino.AppContainer
import me.pallino.data.Project
import me.pallino.data.ProjectId
import me.pallino.data.Space
import me.pallino.data.SpaceId
import me.pallino.data.github.GitHubCode
import me.pallino.data.github.GitHubConnection
import me.pallino.data.github.GitHubPlace
import me.pallino.data.github.GitHubRepository
import me.pallino.data.github.GitHubResult
import me.pallino.data.github.GitHubState
import me.pallino.data.projects.ProjectRepository
import me.pallino.data.spaces.SpaceRepository
import me.pallino.ui.common.Messages
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

data class GitHubUiState(
    /** The server this phone is signed in to can connect GitHub: without it there is nothing to show. */
    val isOffered: Boolean = false,
    /** The connection hasn't been read yet. */
    val isLoading: Boolean = true,
    /** Nothing is known of the connection, as it couldn't be read: there is only trying again. */
    val isUnread: Boolean = false,
    val connection: GitHubConnection? = null,
    /** Where new issues go or, before connecting, where they will; null with no space for them. */
    val place: GitHubPlace? = null,
    /** The spaces they can go to, in the order of the spaces. */
    val spaces: List<Space> = emptyList(),
    /** The projects of the space of [place]. */
    val projects: List<Project> = emptyList(),
    /** The server is looking at GitHub now. */
    val isLooking: Boolean = false,
    /** Something the user asked for is on its way. */
    val isWorking: Boolean = false,
    /** What went wrong with the last thing asked for; null when nothing did. */
    val problem: String? = null,
    val now: Instant = Instant.EPOCH,
    val zone: ZoneId = ZoneOffset.UTC,
) {
    val isConnected: Boolean get() = connection?.state == GitHubState.Active
    /** The code to type on GitHub, while it waits for it. */
    val code: GitHubCode? get() = connection?.takeIf { it.state == GitHubState.Pending }?.code
}

sealed interface GitHubAction {
    /** The page is in front, also after GitHub's in the browser. */
    data object Resumed : GitHubAction
    data object Paused : GitHubAction
    data object Reload : GitHubAction
    data class SpaceChosen(val id: SpaceId) : GitHubAction
    data class ProjectChosen(val id: ProjectId?) : GitHubAction
    data object Connect : GitHubAction
    data object Look : GitHubAction
    /** Ends the connection or, while a code waits, gives it up. */
    data object Disconnect : GitHubAction
}

/**
 * The GitHub issues assigned to the user, as tasks: connecting with a code typed on GitHub, where new issues go,
 * disconnecting. The server does the rest, and the tasks come with the sync. While the page is in front, the server is asked
 * again for as long as something is about to change: the code typed, a look at GitHub finished.
 */
class GitHubViewModel(
    private val gitHub: GitHubRepository,
    spaces: SpaceRepository,
    projects: ProjectRepository,
    private val messages: Messages,
    private val appScope: CoroutineScope,
    private val clock: Clock,
) : ViewModel() {
    /** A look at GitHub under way: how many times more the server is asked how it went, and what the one before it said. */
    private data class Round(val left: Int, val before: Instant?, val troubled: Boolean) {
        fun isOver(c: GitHubConnection) = c.syncedAt != before || (c.problem != null && !troubled) || left <= 0
    }

    private data class Local(
        val isLoading: Boolean = true, val isUnread: Boolean = false, val connection: GitHubConnection? = null,
        /** Chosen here and not sent yet: only before connecting. */
        val chosen: GitHubPlace? = null,
        val round: Round? = null, val isWorking: Boolean = false, val problem: String? = null, val now: Instant,
    ) {
        val isConnected get() = connection?.state == GitHubState.Active
        val isWaiting get() = connection?.state == GitHubState.Pending
    }

    private val local = MutableStateFlow(Local(now = clock.instant()))

    val uiState: StateFlow<GitHubUiState> =
        combine(local, gitHub.observeOffered(), gitHub.observeSpaces(), spaces.observeSpaces(), projects.observeProjects()) { l, offered, alone, all, projects ->
            val place = placeOf(l, alone, all)
            GitHubUiState(
                isOffered = offered, isLoading = l.isLoading, isUnread = l.isUnread, connection = l.connection, place = place,
                // the one they go to already stays, whatever has happened to it since
                spaces = all.filter { it.id in alone || it.id == place?.space }, projects = projects.filter { it.space == place?.space },
                isLooking = l.round != null, isWorking = l.isWorking, problem = l.problem, now = l.now, zone = clock.zone,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GitHubUiState())

    /** Asks again while the page is in front. */
    private var watching: Job? = null
    /** How many things the user has asked for: what the server said before the last one is not shown after it. */
    private var asked = 0

    init {
        viewModelScope.launch { gitHub.observeOffered().collect { if (it) load() else local.value = Local(now = clock.instant()) } }
    }

    fun onAction(action: GitHubAction) {
        when (action) {
            GitHubAction.Resumed -> { watch(); back() }
            GitHubAction.Paused -> { watching?.cancel(); watching = null }
            GitHubAction.Reload -> viewModelScope.launch { load() }
            is GitHubAction.SpaceChosen -> if (uiState.value.place?.space != action.id) choose(GitHubPlace(action.id))
            is GitHubAction.ProjectChosen -> uiState.value.place?.takeIf { it.project != action.id }?.let { choose(it.copy(project = action.id)) }
            GitHubAction.Connect -> uiState.value.place?.let { place -> run(viewModelScope) { gitHub.connect(place).also(::show) } }
            GitHubAction.Look -> run(viewModelScope) { look() }
            GitHubAction.Disconnect -> disconnect()
        }
    }

    private fun placeOf(l: Local, alone: Set<SpaceId>, all: List<Space>): GitHubPlace? =
        if (l.isConnected) l.connection?.place
        else l.chosen?.takeIf { it.space in alone } ?: l.connection?.place?.takeIf { it.space in alone } ?: all.firstOrNull { it.id in alone }?.let { GitHubPlace(it.id) }

    private suspend fun load() {
        local.update { it.copy(isLoading = true, problem = null) }
        val r = gitHub.connection()
        local.update { it.copy(isLoading = false, isUnread = r !is GitHubResult.Done, problem = r.problem()) }
        show(r)
    }

    /** What the server answered. */
    private fun show(r: GitHubResult<GitHubConnection?>) {
        if (r !is GitHubResult.Done) return
        val c = r.value
        val was = local.value.connection
        local.update { l ->
            val round = when {
                c?.state != GitHubState.Active -> null
                // just connected: the first look is under way
                l.round == null && c.syncedAt == null && c.problem == null -> Round(LONG, null, false)
                else -> l.round?.takeUnless { it.isOver(c) }
            }
            l.copy(connection = c, isUnread = false, problem = null, round = round, now = clock.instant())
        }
        if (was?.state == GitHubState.Pending && c?.state == GitHubState.Active) messages.show("Connected to GitHub" + (c.login?.let { " as @$it" } ?: ""))
    }

    private fun watch() {
        watching?.cancel()
        watching = viewModelScope.launch {
            while (true) {
                delay(ASK_EVERY)
                local.update { l -> l.copy(now = clock.instant(), round = l.round?.let { it.copy(left = it.left - 1) }) }
                if (local.value.run { !isWorking && (isWaiting || round != null) }) again()
            }
        }
    }

    /** Asks how the connection is without saying so: when it doesn't work, what is shown stays. */
    private suspend fun again() {
        val mine = asked
        val r = gitHub.connection()
        if (mine != asked) return
        if (r is GitHubResult.Done) show(r) else local.update { l -> l.copy(round = l.round?.takeIf { it.left > 0 }) }
    }

    /** Back in front: the code may have been typed, or the repositories chosen. */
    private fun back() {
        val l = local.value
        if (l.isWorking || l.connection == null) return
        viewModelScope.launch { if (l.isConnected && l.connection.installed.not()) look() else again() }
    }

    private suspend fun look(): GitHubResult<Unit> {
        val before = local.value.connection
        val troubled = before?.problem != null
        val r = gitHub.look()
        // after one that didn't work, another that doesn't can't be told from it: it isn't waited for as long
        if (r is GitHubResult.Done) local.update { it.copy(round = Round(if (troubled) SHORT else LONG, before?.syncedAt, troubled)) }
        return r
    }

    /** Before connecting it is only chosen; after, it is where new issues go from now on. */
    private fun choose(place: GitHubPlace) {
        if (local.value.isConnected) run(viewModelScope) { gitHub.move(place).also(::show) }
        else if (!local.value.isWorking) local.update { it.copy(chosen = place) }
    }

    /** It finishes even if the page is left. */
    private fun disconnect() {
        val waiting = local.value.isWaiting
        run(appScope) {
            gitHub.disconnect().also { r ->
                if (r !is GitHubResult.Done) return@also
                local.update { it.copy(connection = null, round = null) }
                if (!waiting) messages.show("GitHub disconnected")
            }
        }
    }

    /** One thing at a time; what goes wrong is said on the page. */
    private fun run(scope: CoroutineScope, operation: suspend () -> GitHubResult<*>) {
        if (local.value.isWorking) return
        asked++
        local.update { it.copy(isWorking = true, problem = null) }
        scope.launch {
            val r = operation()
            local.update { it.copy(isWorking = false, problem = r.problem()) }
        }
    }

    companion object {
        private const val ASK_EVERY = 3_000L
        /** How many times the server is asked how a look goes: for a minute, or a quarter of one. */
        private const val LONG = 20
        private const val SHORT = 5

        fun factory(container: AppContainer) = viewModelFactory {
            initializer {
                GitHubViewModel(requireNotNull(container.gitHub), container.spaces, container.projects, container.messages, container.appScope, container.clock)
            }
        }
    }
}

package me.pallino.data.github.remote

import me.pallino.data.SpaceId
import me.pallino.data.account.CloudAccount
import me.pallino.data.account.CloudResult
import me.pallino.data.account.remote.CloudSession
import me.pallino.data.github.GitHubCode
import me.pallino.data.github.GitHubConnection
import me.pallino.data.github.GitHubPlace
import me.pallino.data.github.GitHubPlaces
import me.pallino.data.github.GitHubProblem
import me.pallino.data.github.GitHubRefusal
import me.pallino.data.github.GitHubRepository
import me.pallino.data.github.GitHubResult
import me.pallino.data.github.GitHubState
import me.pallino.data.sync.CapabilitiesRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Instant

/**
 * [GitHubRepository] on Pallino Cloud: [api] as whoever [session] says is signed in, for a server whose [capabilities] say it
 * can connect GitHub. The account names spaces and projects by its own ids; [places] says which ones here they are.
 */
internal class CloudGitHubRepository(
    private val session: CloudSession,
    private val api: GitHubApi,
    private val places: GitHubPlaces,
    private val capabilities: CapabilitiesRepository,
) : GitHubRepository {
    override fun observeOffered(): Flow<Boolean> =
        combine(session.account, capabilities.observeCapabilities()) { a, c -> a is CloudAccount.SignedIn && c?.gitHub == true }.distinctUntilChanged()

    override fun observeSpaces(): Flow<Set<SpaceId>> =
        combine(session.account, places.observe()) { a, here -> if (a is CloudAccount.SignedIn) here.alone else emptySet() }.distinctUntilChanged()

    override suspend fun connection(): GitHubResult<GitHubConnection?> = asked { server, token -> api.connection(server, token) }.connection()

    override suspend fun connect(place: GitHubPlace): GitHubResult<GitHubConnection?> = placed(place) { server, token, there -> api.connect(server, token, there) }

    override suspend fun move(place: GitHubPlace): GitHubResult<GitHubConnection?> = placed(place) { server, token, there -> api.move(server, token, there) }

    override suspend fun look(): GitHubResult<Unit> = asked { server, token -> api.look(server, token) }

    override suspend fun disconnect(): GitHubResult<Unit> = asked { server, token -> api.disconnect(server, token) }

    /** [call] with [place] as the account names it. */
    private suspend fun placed(
        place: GitHubPlace, call: suspend (server: String, token: String, there: GitHubPlaceDto) -> CloudResult<GitHubResult<GitHubConnectionDto?>>,
    ): GitHubResult<GitHubConnection?> {
        val here = places.observe().first()
        val space = here.spaces[place.space] ?: return GitHubResult.Refused(GitHubRefusal.NotOnAccount)
        val project = place.project?.let { here.projects[it] ?: return GitHubResult.Refused(GitHubRefusal.NotOnAccount) }
        return asked { server, token -> call(server, token, GitHubPlaceDto(space, project)) }.connection()
    }

    private suspend fun <T> asked(call: suspend (server: String, token: String) -> CloudResult<GitHubResult<T>>): GitHubResult<T> =
        when (val r = session.authorized(call)) {
            is CloudResult.Ok -> r.value
            is CloudResult.Failed -> GitHubResult.Failed(r.error)
        }

    private suspend fun GitHubResult<GitHubConnectionDto?>.connection(): GitHubResult<GitHubConnection?> = when (this) {
        is GitHubResult.Done -> GitHubResult.Done(value?.toModel(places.observe().first()))
        is GitHubResult.Refused -> this
        is GitHubResult.Failed -> this
    }

    private companion object {
        val STATES = mapOf("pending" to GitHubState.Pending, "active" to GitHubState.Active)
        val PROBLEMS = mapOf(
            "code_expired" to GitHubProblem.CodeExpired, "denied" to GitHubProblem.Denied,
            "signed_out" to GitHubProblem.SignedOut, "unreachable" to GitHubProblem.Unreachable,
        )

        fun GitHubConnectionDto.toModel(here: GitHubPlaces.OnAccount): GitHubConnection {
            val space = here.spaces.entries.firstOrNull { it.value.equals(spaceId, ignoreCase = true) }?.key
            val project = here.projects.entries.firstOrNull { it.value.equals(projectId, ignoreCase = true) }?.key
            return GitHubConnection(
                state = STATES[state] ?: GitHubState.Ended,
                problem = PROBLEMS[problem],
                code = if (userCode != null && verificationUrl != null) GitHubCode(userCode, verificationUrl) else null,
                login = login,
                place = space?.let { GitHubPlace(it, project) },
                elsewhere = spaceId != null && space == null,
                installed = installed,
                installUrl = installUrl,
                issues = issues,
                // a time that can't be read is no reason to lose the connection
                syncedAt = syncedAt?.let { runCatching { Instant.parse(it) }.getOrNull() },
            )
        }
    }
}

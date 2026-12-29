package me.pallino.data.github

import me.pallino.data.SpaceId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/** [GitHubRepository] in memory, for ViewModel tests: [connection] is what the server has now. */
class FakeGitHubRepository(offered: Boolean = true) : GitHubRepository {
    val offered = MutableStateFlow(offered)
    val spaces = MutableStateFlow<Set<SpaceId>>(emptySet())
    var connection: GitHubConnection? = null
    /** What every operation gives while it isn't null, instead of doing anything. */
    var failure: GitHubResult<Nothing>? = null
    val calls = mutableListOf<String>()

    private fun <T> answer(call: String, value: () -> T): GitHubResult<T> {
        calls += call
        return failure ?: GitHubResult.Done(value())
    }

    override fun observeOffered(): Flow<Boolean> = offered
    override fun observeSpaces(): Flow<Set<SpaceId>> = spaces

    override suspend fun connection() = answer("connection") { connection }

    override suspend fun connect(place: GitHubPlace) = answer("connect ${place.space.value} ${place.project?.value}") {
        connection = GitHubConnection(GitHubState.Pending, code = CODE, place = place, installUrl = INSTALL)
        connection
    }

    override suspend fun move(place: GitHubPlace) = answer("move ${place.space.value} ${place.project?.value}") {
        connection = connection?.copy(place = place, elsewhere = false)
        connection
    }

    override suspend fun look() = answer("look") { }

    override suspend fun disconnect() = answer("disconnect") { connection = null }

    companion object {
        val CODE = GitHubCode("WDJB-MJHT", "https://github.com/login/device")
        const val INSTALL = "https://github.com/apps/pallino/installations/new"
    }
}

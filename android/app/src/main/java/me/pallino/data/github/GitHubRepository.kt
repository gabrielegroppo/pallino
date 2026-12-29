package me.pallino.data.github

import me.pallino.data.SpaceId
import kotlinx.coroutines.flow.Flow

/**
 * The GitHub account whose assigned issues become tasks of the Pallino Cloud account. The connection is the server's: every
 * operation asks it, and nothing of it is kept on the phone. Each is main-safe.
 */
interface GitHubRepository {
    /** Whether this phone is signed in to a server that can connect GitHub; again when it changes. */
    fun observeOffered(): Flow<Boolean>

    /** The spaces on this phone issues can go to: on the account, and with nobody else in them. */
    fun observeSpaces(): Flow<Set<SpaceId>>

    /** The connection as it is now; null without one. */
    suspend fun connection(): GitHubResult<GitHubConnection?>

    /** Asks for a code to type on GitHub, whose issues will go to [place]; the code still waiting, if there is one. */
    suspend fun connect(place: GitHubPlace): GitHubResult<GitHubConnection?>

    /** New issues go to [place] from now on; the tasks already made stay where they are. */
    suspend fun move(place: GitHubPlace): GitHubResult<GitHubConnection?>

    /** Asks the server to look at GitHub now: what it finds comes with the sync, and [GitHubConnection.syncedAt] moves. */
    suspend fun look(): GitHubResult<Unit>

    /** Ends the connection, or gives up a code. The tasks stay, and no longer follow their issues. */
    suspend fun disconnect(): GitHubResult<Unit>
}

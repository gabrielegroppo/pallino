package me.pallino.data.github

import me.pallino.data.ProjectId
import me.pallino.data.SpaceId
import java.time.Instant

/** Where the account's connection to GitHub is: waiting for the code to be typed there, working, or no longer. */
enum class GitHubState { Pending, Active, Ended }

/** Why a connection ended or, for [Unreachable], why the last look at GitHub of an active one didn't work. */
enum class GitHubProblem { CodeExpired, Denied, SignedOut, Unreachable }

/** What the user types on GitHub, on the page at [url], to connect their account. */
data class GitHubCode(val text: String, val url: String)

/** Where new issues go: a space the user is alone in, and maybe a project of it. */
data class GitHubPlace(val space: SpaceId, val project: ProjectId? = null)

/**
 * The account's connection to GitHub, as the server has it: it makes a task of each open issue assigned to the user, and the
 * sync brings it as any other.
 */
data class GitHubConnection(
    val state: GitHubState,
    val problem: GitHubProblem? = null,
    /** Only while [GitHubState.Pending]. */
    val code: GitHubCode? = null,
    /** The GitHub username; null until GitHub has said it. */
    val login: String? = null,
    /** Null when new issues have nowhere to go (the space is gone, or no longer the user's alone), and when [elsewhere]. */
    val place: GitHubPlace? = null,
    /** New issues go to a space that isn't on this phone. */
    val elsewhere: Boolean = false,
    /** The GitHub App is installed somewhere: until then no repository's issues can come. */
    val installed: Boolean = false,
    /** The page of GitHub where the user chooses the repositories. */
    val installUrl: String = "",
    /** How many tasks to do follow an issue. */
    val issues: Int = 0,
    /** The last look at GitHub that worked. */
    val syncedAt: Instant? = null,
)

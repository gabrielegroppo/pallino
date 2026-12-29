package me.pallino.data.github

import me.pallino.data.account.CloudError

/** What an operation of [GitHubRepository] did. */
sealed interface GitHubResult<out T> {
    data class Done<out T>(val value: T) : GitHubResult<T>

    /** The account said no, for [reason]; nothing changed. */
    data class Refused(val reason: GitHubRefusal) : GitHubResult<Nothing>

    /** The account couldn't be asked, or failed: nothing changed. */
    data class Failed(val error: CloudError) : GitHubResult<Nothing>
}

/** Why the account refused. */
enum class GitHubRefusal {
    /** GitHub gave the server no code: it is down, or refuses the server's GitHub App. */
    NoAnswer,
    /** The account is connected already, from another device. */
    AlreadyConnected,
    /** Somebody else is in the space: they would read the titles of private repositories. */
    SpaceShared,
    /** The space, the project or the connection isn't on the account any more. */
    NotFound,
    /** The space or the project hasn't reached the account yet (it will at the next sync). */
    NotOnAccount,
    /** The server has no GitHub App. */
    NotAvailable,
}

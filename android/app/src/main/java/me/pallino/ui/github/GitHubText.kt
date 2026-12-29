package me.pallino.ui.github

import me.pallino.data.github.GitHubConnection
import me.pallino.data.github.GitHubProblem
import me.pallino.data.github.GitHubRefusal
import me.pallino.data.github.GitHubResult
import me.pallino.data.github.GitHubState
import me.pallino.ui.common.text
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * What a person reads of their connection to GitHub (Pallino Web's logic/github/gitHubText.ts says the same).
 */

/** What to tell the user when the account didn't do what was asked; null when it did. */
fun GitHubResult<*>.problem(): String? = when (this) {
    is GitHubResult.Done -> null
    is GitHubResult.Failed -> error.text()
    is GitHubResult.Refused -> when (reason) {
        GitHubRefusal.NoAnswer -> "GitHub doesn't answer: try again in a while"
        GitHubRefusal.AlreadyConnected -> "GitHub is connected already, from another device"
        GitHubRefusal.SpaceShared -> "Issues go only to a space with nobody else in it"
        GitHubRefusal.NotFound -> "That space or project isn't on the account any more"
        GitHubRefusal.NotOnAccount -> "The space or the project reaches your account at the next sync: try again in a moment"
        GitHubRefusal.NotAvailable -> "This server can't connect GitHub"
    }
}

/** What happened to the connection; null when all is well. */
fun GitHubConnection.trouble(): String? = when (state) {
    GitHubState.Pending -> null
    GitHubState.Active -> if (problem == null) null else "GitHub couldn't be reached last time: Pallino Cloud tries again by itself"
    GitHubState.Ended -> when (problem) {
        GitHubProblem.CodeExpired -> "The code expired before it was typed on GitHub"
        GitHubProblem.Denied -> "GitHub was told not to connect"
        else -> "GitHub has ended the connection. Your tasks are still here: connect again to keep them in step with their issues."
    }
}

/** "3 issues to do · Looked just now". */
fun GitHubConnection.status(now: Instant, zone: ZoneId): String {
    val looked = syncedAt ?: return if (problem == null) LOOKING else "No issues yet"
    val todo = when (issues) {
        0 -> "No issues to do"
        1 -> "1 issue to do"
        else -> "$issues issues to do"
    }
    return "$todo · Looked ${lookedText(looked, now, zone)}"
}

internal const val LOOKING = "Looking at your issues…"

private fun lookedText(at: Instant, now: Instant, zone: ZoneId): String {
    val minutes = Duration.between(at, now).toMinutes()
    val there = at.atZone(zone)
    return when {
        minutes < 1 -> "just now"
        minutes == 1L -> "1 minute ago"
        minutes < 60 -> "$minutes minutes ago"
        there.toLocalDate() == now.atZone(zone).toLocalDate() -> "today at ${there.format(TIME)}"
        else -> "on ${there.format(DAY)} at ${there.format(TIME)}"
    }
}

private val TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

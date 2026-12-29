package me.pallino.ui.github

import me.pallino.data.github.GitHubConnection
import me.pallino.data.github.GitHubProblem
import me.pallino.data.github.GitHubState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class GitHubTextTest {
    private val now = Instant.parse("2026-12-29T10:00:00Z")
    private val rome = ZoneId.of("Europe/Rome")
    private val active = GitHubConnection(GitHubState.Active, issues = 3, syncedAt = now)
    private fun looked(at: String, issues: Int = 3) = active.copy(issues = issues, syncedAt = Instant.parse(at)).status(now, rome)

    @Test fun theStatusCountsTheIssuesAndSaysWhenItLooked() {
        assertEquals("3 issues to do · Looked just now", active.status(now, rome))
        assertEquals("1 issue to do · Looked 1 minute ago", looked("2026-12-29T09:58:30Z", issues = 1))
        assertEquals("No issues to do · Looked 59 minutes ago", looked("2026-12-29T09:00:30Z", issues = 0))
        assertEquals("3 issues to do · Looked today at 07:05", looked("2026-12-29T06:05:00Z"))
        assertEquals("3 issues to do · Looked on 28 Dec at 23:30", looked("2026-12-28T22:30:00Z"))
        // the server's clock a little ahead of the phone's
        assertEquals("3 issues to do · Looked just now", looked("2026-12-29T10:00:20Z"))
    }

    @Test fun beforeTheFirstLookThereIsNothingToCount() {
        assertEquals("Looking at your issues…", active.copy(syncedAt = null).status(now, rome))
        assertEquals("No issues yet", active.copy(syncedAt = null, problem = GitHubProblem.Unreachable).status(now, rome))
    }

    @Test fun onlyWhatWentWrongIsSaid() {
        assertNull(active.trouble())
        assertNull(GitHubConnection(GitHubState.Pending).trouble())
        assertEquals("GitHub couldn't be reached last time: Pallino Cloud tries again by itself", active.copy(problem = GitHubProblem.Unreachable).trouble())
        assertEquals("The code expired before it was typed on GitHub", GitHubConnection(GitHubState.Ended, GitHubProblem.CodeExpired).trouble())
        assertEquals("GitHub was told not to connect", GitHubConnection(GitHubState.Ended, GitHubProblem.Denied).trouble())
        val ended = "GitHub has ended the connection. Your tasks are still here: connect again to keep them in step with their issues."
        assertEquals(ended, GitHubConnection(GitHubState.Ended, GitHubProblem.SignedOut).trouble())
        assertEquals(ended, GitHubConnection(GitHubState.Ended).trouble())
    }
}

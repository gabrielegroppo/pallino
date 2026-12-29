package me.pallino.ui.news

import me.pallino.data.news.local.ReleasesReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The `whats-new.md` the app carries: the page can show all of it. */
class WhatsNewFileTest {
    @Test fun theAppsOwnNewsAreShortNewestFirstAndEachPartHasItsIcon() {
        val releases = ReleasesReader.read(File("src/main/assets/whats-new.md").readText())
        assertTrue(releases.isNotEmpty())
        // only the first may have no version yet
        val days = releases.dropWhile { it.version == null }.map { requireNotNull(it.day) { "${it.version} has no day" } }
        assertEquals(days.sortedDescending(), days)
        assertEquals(releases.size, releases.map { it.version }.distinct().size)
        for (release in releases) for (news in release.news) {
            assertNotNull("no icon for ${news.part}, in ${release.version}", iconOf(news.part))
            for (line in news.lines) assertTrue("too long for What's new: $line", line.length <= 100)
        }
    }
}

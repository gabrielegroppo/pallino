package me.pallino.data.news

import me.pallino.data.news.local.ReleasesReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.time.LocalDate

/** How `whats-new.md` is read. */
class ReleasesReaderTest {
    @Test fun aVersionHasItsDayAndItsNewsByPart() {
        val releases = ReleasesReader.read("# Title\n\nWords about the file.\n- not news\n\n## [1.2.0] - 2026-05-06\n\n### Timeline\n- One\n- Two\n\n### Notes\n- Three\n\n## [1.1.0] - 2026-04-01\n### Focus\n- Four\n")
        assertEquals(
            listOf(
                Release("1.2.0", LocalDate.of(2026, 5, 6), listOf(News("Timeline", listOf("One", "Two")), News("Notes", listOf("Three")))),
                Release("1.1.0", LocalDate.of(2026, 4, 1), listOf(News("Focus", listOf("Four")))),
            ),
            releases,
        )
    }

    @Test fun aVersionOrAPartWithNothingToSayIsNotThere() {
        val releases = ReleasesReader.read("## [Unreleased]\n\n## [1.2.0] - 2026-05-06\n### Notes\n### Focus\n- One\n")
        assertEquals(listOf(Release("1.2.0", LocalDate.of(2026, 5, 6), listOf(News("Focus", listOf("One"))))), releases)
        assertEquals(emptyList<Release>(), ReleasesReader.read(""))
    }

    @Test fun whatWasReadBeforeItHadAVersionIsNotNewWhenItGetsOne() {
        val before = ReleasesReader.read("## [Unreleased]\n### Notes\n- One\n").single()
        assertEquals(null, before.version)
        assertEquals(before.mark, ReleasesReader.read("## [1.2.0] - 2026-05-06\n### Notes\n- One\n").single().mark)
        assertNotEquals(before.mark, ReleasesReader.read("## [1.2.0] - 2026-05-06\n### Notes\n- One\n- Two\n").single().mark)
    }
}

package me.pallino.logic.news

import me.pallino.data.news.News
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** The other cases are in contracts/whats-new.json, which both apps read. */
class ReleaseNotesTest {
    @Test fun aThingWithoutAPartIsNotNews() {
        assertEquals(emptyList(), readReleases("## [1.0.0] - 2026-01-01\n- One\n"))
        assertEquals(listOf(WrittenRelease("1.0.0", null, listOf(News("Notes", listOf("One"))))), readReleases("## [1.0.0]\r\n### Notes\r\n- One  \r\n"))
    }

    @Test fun theMarkIsOfWhatItSays() {
        fun mark(text: String) = newsMark(readReleases(text).single().news)
        val one = mark("## [Unreleased]\n### Notes\n- One\n")
        assertEquals(one, mark("## [1.0.0] - 2026-01-01\n\n### Notes\n- One\n"))
        assertNotEquals(one, mark("## [1.0.0] - 2026-01-01\n### Notes\n- One\n- Two\n"))
    }
}

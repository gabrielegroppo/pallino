package me.pallino.data.news.local

import me.pallino.data.news.News
import me.pallino.data.news.Release
import java.time.LocalDate

/** Reads `whats-new.md`: a version is "## [0.34.0] - 2026-12-27", or "## [Unreleased]", a part of the app "### Timeline", and a thing "- …". */
internal object ReleasesReader {
    private val VERSION = Regex("## \\[(.+?)](?: - (\\d{4}-\\d{2}-\\d{2}))?")

    /** A version with nothing to say is none. */
    fun read(text: String): List<Release> {
        val releases = mutableListOf<Release>()
        for (line in text.lines().map(String::trimEnd)) {
            val version = VERSION.matchEntire(line)
            val last = releases.lastOrNull()
            when {
                version != null -> releases += Release(version.groupValues[1].takeIf { it != "Unreleased" }, version.groupValues[2].ifEmpty { null }?.let(LocalDate::parse), emptyList())
                last == null -> Unit
                line.startsWith("### ") -> releases[releases.lastIndex] = last.copy(news = last.news + News(line.removePrefix("### "), emptyList()))
                line.startsWith("- ") -> last.news.lastOrNull()?.let { part ->
                    releases[releases.lastIndex] = last.copy(news = last.news.dropLast(1) + part.copy(lines = part.lines + line.removePrefix("- ")))
                }
            }
        }
        return releases.map { r -> r.copy(news = r.news.filter { it.lines.isNotEmpty() }) }.filter { it.news.isNotEmpty() }
    }
}

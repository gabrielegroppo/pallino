package me.pallino.logic.news

import me.pallino.data.news.News

/** A version as `whats-new.md` has it: its [day] is ISO ("2026-12-27"); with no [version] and [day] it isn't out yet. */
data class WrittenRelease(val version: String?, val day: String?, val news: List<News>)

private val version = Regex("## \\[(.+?)\\](?: - (\\d{4}-\\d{2}-\\d{2}))?")

/**
 * Reads `whats-new.md`, the newest version first: a version is "## [0.34.0] - 2026-12-27", or "## [Unreleased]", a part of
 * the app "### Timeline", and a thing "- …". A part or a version with nothing to say is none.
 */
fun readReleases(text: String): List<WrittenRelease> {
    val releases = mutableListOf<WrittenRelease>()
    for (line in text.lines().map(String::trimEnd)) {
        val head = version.matchEntire(line)
        val last = releases.lastOrNull()
        when {
            head != null -> releases += WrittenRelease(head.groupValues[1].takeIf { it != "Unreleased" }, head.groupValues[2].ifEmpty { null }, emptyList())
            last == null -> Unit
            line.startsWith("### ") -> releases[releases.lastIndex] = last.copy(news = last.news + News(line.removePrefix("### "), emptyList()))
            line.startsWith("- ") -> last.news.lastOrNull()?.let { part ->
                releases[releases.lastIndex] = last.copy(news = last.news.dropLast(1) + part.copy(lines = part.lines + line.removePrefix("- ")))
            }
        }
    }
    return releases.map { r -> r.copy(news = r.news.filter { it.lines.isNotEmpty() }) }.filter { it.news.isNotEmpty() }
}

/** The same for as long as a version says the same: given its number, what was read already isn't new again. */
fun newsMark(news: List<News>): String = news.hashCode().toString(16)

package me.pallino.data.news

import me.pallino.logic.news.newsMark
import java.time.LocalDate

/** What a version of the app brings, as it says it itself; with no [version] and [day] it isn't out yet. */
data class Release(val version: String?, val day: LocalDate?, val news: List<News>) {
    /** The same for as long as it says the same: given its version, what was read already isn't new again. */
    val mark: String get() = newsMark(news)
}

@file:OptIn(ExperimentalJsExport::class)

import me.pallino.logic.news.WrittenRelease
import me.pallino.logic.news.newsMark
import me.pallino.logic.news.readReleases

/** JS boundary of `whats-new.md`: its versions, newest first; [parts] has as many as [lines] has lists. */
@JsExport
class ReleaseNews internal constructor(release: WrittenRelease) {
    val version = release.version
    val day = release.day
    val parts = release.news.map { it.part }.toTypedArray()
    val lines = release.news.map { it.lines.toTypedArray() }.toTypedArray()
    val mark = newsMark(release.news)
}

@JsExport
fun releaseNews(text: String): Array<ReleaseNews> = readReleases(text).map(::ReleaseNews).toTypedArray()

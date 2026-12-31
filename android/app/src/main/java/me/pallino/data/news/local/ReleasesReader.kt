package me.pallino.data.news.local

import me.pallino.data.news.Release
import me.pallino.logic.news.readReleases
import java.time.LocalDate

/** `whats-new.md` as the core reads it ([readReleases]), with its days as dates. */
internal object ReleasesReader {
    fun read(text: String): List<Release> = readReleases(text).map { Release(it.version, it.day?.let(LocalDate::parse), it.news) }
}

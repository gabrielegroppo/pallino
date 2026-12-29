package me.pallino.data.news

/** What each version of the app brings, and how much of it was read on this phone. */
interface NewsRepository {
    /** The newest first. */
    suspend fun releases(): List<Release>

    /** The [Release.mark] of the last one read, or null when none ever was. */
    suspend fun seen(): String?

    suspend fun setSeen(mark: String)

    /** The app was updated since it was installed: with nothing [seen], what tells an older version from a first start. */
    suspend fun wasUpdated(): Boolean
}

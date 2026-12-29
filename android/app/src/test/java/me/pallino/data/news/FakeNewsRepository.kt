package me.pallino.data.news

/** [NewsRepository] in memory: [seen] is the mark kept on this phone. */
class FakeNewsRepository(var releases: List<Release>, var seen: String? = null, var updated: Boolean = false) : NewsRepository {
    override suspend fun releases() = releases
    override suspend fun seen() = seen
    override suspend fun setSeen(mark: String) { seen = mark }
    override suspend fun wasUpdated() = updated
}

package me.pallino.data.news.local

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.pallino.data.news.NewsRepository
import me.pallino.data.news.Release
import java.io.File

/** What the app carries with it (`whats-new.md`), and in [file], which no backup takes to another phone, the last one read. */
class PhoneNewsRepository(private val context: Context, private val file: File) : NewsRepository {
    override suspend fun releases(): List<Release> = withContext(Dispatchers.IO) { ReleasesReader.read(context.assets.open("whats-new.md").bufferedReader().use { it.readText() }) }

    override suspend fun seen(): String? = withContext(Dispatchers.IO) { runCatching { file.readText() }.getOrNull()?.ifBlank { null } }

    // one that can't be kept is only shown again
    override suspend fun setSeen(mark: String): Unit = withContext(Dispatchers.IO) { runCatching { file.writeText(mark) } }

    override suspend fun wasUpdated(): Boolean = withContext(Dispatchers.IO) { context.packageManager.getPackageInfo(context.packageName, 0).run { lastUpdateTime > firstInstallTime } }
}

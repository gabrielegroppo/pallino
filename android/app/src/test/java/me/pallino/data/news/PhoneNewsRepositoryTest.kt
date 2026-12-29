package me.pallino.data.news

import android.content.pm.PackageInfo
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import me.pallino.PallinoApp
import me.pallino.data.news.local.PhoneNewsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** What the app carries with it, and what this phone keeps of it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhoneNewsRepositoryTest {
    private val app = ApplicationProvider.getApplicationContext<PallinoApp>()
    private fun repository() = PhoneNewsRepository(app, File(app.noBackupFilesDir, "news-test"))

    @Test fun theNewsAreInTheAppAndTheLastReadStaysOnThePhone() = runBlocking {
        val newest = repository().releases().first()
        assertTrue(newest.news.isNotEmpty())
        assertNull(repository().seen())
        repository().setSeen(newest.mark)
        assertEquals(newest.mark, repository().seen())
    }

    @Test fun anUpdateIsToldFromAFirstInstall() = runBlocking {
        val info: PackageInfo = shadowOf(app.packageManager).getInternalMutablePackageInfo(app.packageName)
        info.firstInstallTime = 1_000
        info.lastUpdateTime = 1_000
        assertFalse(repository().wasUpdated())
        info.lastUpdateTime = 2_000
        assertTrue(repository().wasUpdated())
    }
}

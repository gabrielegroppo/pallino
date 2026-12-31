package me.pallino

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import me.pallino.data.TaskId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What another app writes to open a task: names that stay, and an id that can be anything. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OpenTaskTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val id = "3f2b8c1e-5d47-4a90-9c36-0e1f2a3b4c5d"

    /** Written as another app does, without this one's code. */
    private fun asked(id: String?) = Intent("me.pallino.action.OPEN_TASK").putExtra("me.pallino.extra.TASK_ID", id)

    @Test fun otherAppsReachTheAppThroughTheAction() {
        val activities = context.packageManager.queryIntentActivities(asked(id).setPackage(context.packageName), PackageManager.MATCH_DEFAULT_ONLY)
        assertEquals(listOf(MainActivity::class.java.name), activities.map { it.activityInfo.name })
        assertTrue(activities.single().activityInfo.exported)
    }

    @Test fun theIdIsTheOneOfTheApi() {
        assertTrue(OpenTask.isIn(asked(id)))
        assertEquals(TaskId(id), OpenTask.taskIn(asked(id)))
        assertEquals(TaskId(id), OpenTask.taskIn(asked(id.uppercase())))
        assertFalse(OpenTask.isIn(Intent(Intent.ACTION_MAIN)))
        assertFalse(OpenTask.isIn(null))
    }

    @Test fun anythingElseIsNoTask() {
        listOf(null, "", "1", "$id ", "$id\n", "$id' OR 1=1", id.replace("-", ""), "../$id", "x".repeat(100_000)).forEach { assertNull(it?.take(60), OpenTask.taskIn(asked(it))) }
        assertNull(OpenTask.taskIn(Intent(OpenTask.ACTION)))
        assertNull(OpenTask.taskIn(Intent(OpenTask.ACTION).putExtra(OpenTask.EXTRA_ID, 7)))
    }
}

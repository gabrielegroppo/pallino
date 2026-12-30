package me.pallino

import android.app.Application
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.view.View
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The ways to the sheet for a task from the home screen: the launcher's shortcut, the widget, the action. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NewTaskTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test fun otherAppsReachTheSheetThroughTheAction() {
        val intent = Intent(NewTask.ACTION).setPackage(context.packageName)
        val activities = context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        // one, or Android would ask which
        assertEquals(listOf(QuickAddActivity::class.java.name), activities.map { it.activityInfo.name })
        assertTrue(activities.single().activityInfo.exported)
    }

    /** Over the app one is in, and away from Pallino's: neither moves, and nothing of it is among the recent apps. */
    @Test fun theSheetHasATaskOfItsOwn() {
        val sheet = context.packageManager.getActivityInfo(ComponentName(context, QuickAddActivity::class.java), 0)
        assertNull(sheet.taskAffinity)
        // singleInstance would have Android refuse the microphone and the notifications without asking
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TASK, sheet.launchMode)
        assertTrue(sheet.flags and ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS != 0)
        assertEquals(R.style.Theme_Pallino_Over, sheet.themeResource)
    }

    /** The names from before the package was me.pallino: what home screens and automations already hold keeps working. */
    @Test fun theOldNamesStay() {
        assertEquals("com.gabriele.pallino.NEW_TASK", NewTask.ACTION)
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName)
        val icon = context.packageManager.queryIntentActivities(launcher, 0).single().activityInfo
        assertEquals("com.gabriele.pallino.MainActivity", icon.name) // the alias, one icon only
        assertEquals(MainActivity::class.java.name, icon.targetActivity)
        val old = Intent(NewTask.ACTION).setClassName(context.packageName, "com.gabriele.pallino.MainActivity")
        assertNotNull(context.packageManager.resolveActivity(old, 0)) // a pinned New task shortcut
        val update = Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).setPackage(context.packageName)
        val widgets = context.packageManager.queryBroadcastReceivers(update, 0).map { it.activityInfo.name }
        assertEquals(listOf("com.gabriele.pallino.NewTaskWidget"), widgets)
    }

    @Test fun recentsBringingTheAppBackIsNoNewTask() {
        assertTrue(NewTask.isIn(NewTask.inTheApp(context)))
        assertFalse(NewTask.isIn(NewTask.inTheApp(context).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)))
        assertFalse(NewTask.isIn(Intent(Intent.ACTION_MAIN)))
        assertFalse(NewTask.isIn(null))
    }

    @Test fun theShortcutOpensTheSheet() {
        NewTask.publishShortcut(context)
        // set again on the next start: still one
        NewTask.publishShortcut(context)
        val shortcut = ShortcutManagerCompat.getDynamicShortcuts(context).single()
        assertEquals("New task", shortcut.shortLabel)
        assertTrue(NewTask.isIn(shortcut.intent))
        assertEquals(QuickAddActivity::class.java.name, shortcut.intent.component?.className)
        // not clearing a task, as a static shortcut does: a sheet left with words on it is found with them
        assertEquals(0, shortcut.intent.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }

    @Test fun theWidgetOpensTheSheet() {
        val manager = AppWidgetManager.getInstance(context)
        val id = shadowOf(manager).createWidget(com.gabriele.pallino.NewTaskWidget::class.java, R.layout.widget_new_task)
        val widget = shadowOf(manager).getViewFor(id)
        assertEquals(context.getString(R.string.new_task), widget.contentDescription)
        assertNotNull(PendingIntent.getActivity(context, 0, NewTask.intent(context), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE))
        widget.findViewById<View>(R.id.widget_new_task).performClick()
        val started = shadowOf(context as Application).nextStartedActivity
        assertTrue(NewTask.isIn(started))
        assertEquals(QuickAddActivity::class.java.name, started.component?.className)
    }
}

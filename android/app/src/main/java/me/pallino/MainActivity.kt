package me.pallino

import me.pallino.ui.theme.*
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.lifecycleScope
import me.pallino.data.AutoBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.pallino.notify.Notifier
import me.pallino.notify.ReminderAlarms
import me.pallino.ui.Open
import me.pallino.ui.Pallino
import me.pallino.data.logProblem
import me.pallino.logic.sharing.InvitationLink

class MainActivity : ComponentActivity() {
    /** Where a notification or another app send this one; it clears it once there. */
    private val toOpen = mutableStateOf<Open?>(null)
    private var pendingOpening: Open? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        Appearance.readPhone(this)
        // turned on its side while it was still looking for the task another app asks for: it goes on
        if (savedInstanceState == null || savedInstanceState.getBoolean(OPENING)) pendingOpening = openIn(intent) ?: Open.App
        if (savedInstanceState == null) takeInvite(intent)
        // the launcher's New task shortcut, off the main thread: it is a call to the system
        if (savedInstanceState == null) lifecycleScope.launch(Dispatchers.IO) {
            runCatching { NewTask.publishShortcut(applicationContext) }.onFailure { logProblem("setting the New task shortcut", it) }
        }
        setContent {
            PallinoTheme {
                Pallino(open = toOpen.value, onOpened = { toOpen.value = null })
            }
        }
    }

    /**
     * An invitation the app was opened with, from its QR code (`pallino://invite#…`) or its link (`…/invite#…`): the
     * root of the UI asks whether to join.
     */
    private fun takeInvite(intent: Intent) {
        val link = intent.data?.takeIf { intent.action == Intent.ACTION_VIEW && !it.fragment.isNullOrEmpty() }
            ?.takeIf { it.path == "/invite" || (it.scheme == InvitationLink.SCHEME && it.host == InvitationLink.HOST) } ?: return
        (application as PallinoApp).container.openedInvite.value = link.toString()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(OPENING, (toOpen.value ?: pendingOpening) is Open.TaskAsked)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingOpening = openIn(intent) ?: Open.App
        takeInvite(intent)
    }

    override fun onRestart() {
        super.onRestart()
        if (pendingOpening == null) pendingOpening = Open.App
    }

    override fun onStart() {
        super.onStart()
        // while on screen, a change to the spaces on another phone shows here at once
        (application as PallinoApp).container.keepInSync?.listen()
    }

    override fun onStop() {
        (application as PallinoApp).container.keepInSync?.stopListening()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        pendingOpening?.let { toOpen.value = it; pendingOpening = null }
        val c = (application as PallinoApp).container
        lifecycleScope.launch {
            // back after midnight: "Today" is the new day; and the next reminder is set (after an update, say)
            c.today.refresh()
            ReminderAlarms.reschedule(this@MainActivity)
            // a name changed on another phone comes here, one changed here goes there (in the app scope: it may take a while)
            c.appScope.launch { c.syncProfile() }
            // spaces changed on another phone come here, and what changed here goes there
            c.keepInSync?.now()
            // the day's automatic backup, written off the main thread
            val hasOwnData = c.tasks.getTasks().isNotEmpty() || c.notes.getNotes().isNotEmpty()
            AutoBackup.due(this@MainActivity, c.settings.getSettings(), hasOwnData) { c.transfer.exportBackup() }?.let { p ->
                withContext(Dispatchers.IO) { runCatching { AutoBackup.write(applicationContext, p) }.onFailure { logProblem("writing the day's backup", it) } }
            }
        }
    }

    private fun openIn(intent: Intent?): Open? = when {
        intent == null -> null
        NewTask.isIn(intent) -> Open.NewTask
        OpenTask.isIn(intent) -> Open.TaskAsked(OpenTask.taskIn(intent))
        Notifier.taskIn(intent) != null -> Open.Task(Notifier.taskIn(intent)!!)
        intent.getStringExtra(Notifier.EXTRA_OPEN) == Notifier.OPEN_TASKS -> Open.Tasks
        intent.getStringExtra(Notifier.EXTRA_OPEN) == Notifier.OPEN_REVIEW -> Open.Review
        else -> null
    }

    private companion object {
        const val OPENING = "opening"
    }
}

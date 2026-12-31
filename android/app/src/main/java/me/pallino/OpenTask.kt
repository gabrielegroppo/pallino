package me.pallino

import android.content.Intent
import me.pallino.data.TaskId

/**
 * A task opened by another app, as Pallino opens an event in the calendar app: [ACTION], with the task's id in [EXTRA_ID],
 * the one Pallino Cloud's API gives it. Other apps write these names, so they stay (docs/OTHER-APPS.md). Any app can ask,
 * and all it gets is the page shown: nothing is changed, and nothing is told to it.
 */
object OpenTask {
    const val ACTION = "me.pallino.action.OPEN_TASK"
    const val EXTRA_ID = "me.pallino.extra.TASK_ID"
    private val uuid = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")

    fun isIn(intent: Intent?): Boolean = intent?.action == ACTION

    /** The task [intent] asks for; null when what it says is no task's id. */
    fun taskIn(intent: Intent): TaskId? = intent.getStringExtra(EXTRA_ID)?.lowercase()?.takeIf(uuid::matches)?.let(::TaskId)
}

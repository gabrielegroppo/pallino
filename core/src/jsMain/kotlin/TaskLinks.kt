@file:OptIn(ExperimentalJsExport::class)

import me.pallino.logic.tasks.TaskLink

/** JS boundary of [TaskLink]: the first web address in a task's description, and how it is shown. */
@JsExport
fun taskLink(description: String): String? = TaskLink.of(description)

@JsExport
fun taskLinkShown(link: String): String = TaskLink.shown(link)

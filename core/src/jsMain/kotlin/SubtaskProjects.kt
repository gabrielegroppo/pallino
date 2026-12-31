@file:OptIn(ExperimentalJsExport::class)

import me.pallino.logic.projects.projectOfSubtask

/** JS boundary of [projectOfSubtask]: projects by their ids. */
@JsExport
fun subtaskProject(own: String?, was: String?, now: String?, fits: (String) -> Boolean): String? = projectOfSubtask(own, was, now, fits)

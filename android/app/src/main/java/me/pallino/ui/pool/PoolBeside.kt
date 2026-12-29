package me.pallino.ui.pool

import androidx.compose.runtime.Composable
import me.pallino.data.ProjectId
import me.pallino.data.SpaceId
import me.pallino.data.TaskId

/**
 * What the days are given by the tasks, which they are another way to see: what is chosen there, which they stay with. The bar
 * is under both, so they have none of their own.
 */
class PoolBeside(
    /** The space chosen, or null for all of them. */
    val space: SpaceId?,
    /** The projects chosen (one "#" can be several, each in its space), or null for all of them. */
    val projects: Set<ProjectId>?,
    /** What the top of the tasks has at its right, in the same place: the way back to the list, and the user. */
    val top: @Composable () -> Unit = {},
    /** What a tap on a task does: it opens over the page, as in the list. */
    val onOpen: (TaskId) -> Unit = {},
    /** The name of the project chosen, to take it off; nothing when there is none. */
    val chosen: @Composable () -> Unit,
)

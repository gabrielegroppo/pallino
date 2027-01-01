package me.pallino.ui.spaces

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.pallino.data.spaces.SpaceNameConflict
import me.pallino.logic.spaces.ProjectMove
import me.pallino.ui.theme.Ink

/**
 * Two spaces made apart have one name. Nothing has mixed, and both stay as they are until the user answers: a tap
 * outside doesn't close it. [moves] says what a merge would do to the projects, [others] who else is in the space kept: what
 * was only the user's would be theirs too, so it is said before. Without [canMerge] it only says that they are two.
 */
@Composable
fun SpaceConflictDialog(
    conflict: SpaceNameConflict,
    moves: List<ProjectMove>,
    others: List<String> = emptyList(),
    canMerge: Boolean = true,
    onAction: (SpaceConflictAction) -> Unit,
) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Two spaces called “${conflict.keptName}”") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "They were made apart, so they are different spaces, and the second is now called “${conflict.renamedName}”. " +
                        if (canMerge) "Keep both, or merge them: what is in “${conflict.renamedName}” moves to “${conflict.keptName}”."
                        else "They stay two: you can merge only spaces that are yours.",
                )
                if (moves.isNotEmpty()) {
                    Text("If you merge:")
                    ProjectMoveLines(moves, conflict.renamedName, conflict.keptName)
                }
                if (others.isNotEmpty()) SharedWarning(conflict.keptName, others)
            }
        },
        confirmButton = {
            if (canMerge) TextButton(onClick = { onAction(SpaceConflictAction.Merge(conflict)) }) { Text("Merge") }
            else TextButton(onClick = { onAction(SpaceConflictAction.KeepBoth(conflict)) }) { Text("OK") }
        },
        dismissButton = {
            if (canMerge) TextButton(onClick = { onAction(SpaceConflictAction.KeepBoth(conflict)) }) { Text("Keep both") }
        },
    )
}

/** Said before the user's things go to [space], which [others] are in too. */
@Composable
internal fun SharedWarning(space: String, others: List<String>) {
    val who = if (others.size > 2) "${others.size} other people" else others.joinToString(" and ")
    Text("“$space” is shared: $who would see everything you move there.", color = Ink.Danger)
}

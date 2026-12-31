package me.pallino.ui.tasks

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.pallino.data.TaskId
import me.pallino.data.tasks.TaskConflict
import me.pallino.ui.AppIcons
import me.pallino.ui.LocalToday
import me.pallino.ui.theme.Ink

/**
 * The conflict to settle, wherever the user is: when the app is [free], and not over what is being written (the keyboard
 * is up), unless they asked for it. Once shown it stays. [onOpenTask]: the task's page, to write something else.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskConflictAsked(state: TaskConflictUiState, free: Boolean, onAction: (TaskConflictAction) -> Unit, onOpenTask: (TaskId) -> Unit) {
    val asks = free && state.current != null
    val writing = WindowInsets.isImeVisible && !state.wanted
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(asks, writing) { shown = asks && (shown || !writing) }
    if (asks && shown) state.current?.let { conflict ->
        TaskConflictDialog(conflict, state.all.size - 1, onAction) {
            onAction(TaskConflictAction.PutOff)
            onOpenTask(conflict.task)
        }
    }
}

/**
 * Two people changed the same thing: what it was, what each put, and which stays. Nothing is lost by closing it: the
 * other's value stays in the task, and this waits. [others]: how many more there are after it. [onEdit]: the task's
 * page, to write something else.
 */
@Composable
fun TaskConflictDialog(conflict: TaskConflict, others: Int, onAction: (TaskConflictAction) -> Unit, onEdit: () -> Unit) {
    val (mine, theirs) = conflictAnswers(conflict)
    val field = conflict.kind.asked != null
    AlertDialog(
        onDismissRequest = { onAction(TaskConflictAction.PutOff) },
        title = { Text("Conflicting change") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(conflictStory(conflict))
                if (field) {
                    val today = LocalToday.current
                    val hours24 = DateFormat.is24HourFormat(LocalContext.current)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Value("Before", partLabel(conflict.base, today, hours24))
                        Value("Yours", partLabel(conflict.mine, today, hours24), strong = true)
                        Value(theirName(conflict), partLabel(conflict.theirs, today, hours24))
                    }
                    Text("Until you choose, the task has ${theirName(conflict).replaceFirstChar { if (conflict.by.isEmpty()) it.lowercaseChar() else it }}.", fontSize = 13.sp)
                }
                if (others > 0) Text("$others more after this", fontSize = 13.sp)
            }
        },
        confirmButton = { TextButton(onClick = { onAction(TaskConflictAction.Settled(conflict, mine = true)) }) { Text(mine) } },
        dismissButton = {
            if (field) TextButton(onClick = onEdit) { Text("Edit") } else TextButton(onClick = { onAction(TaskConflictAction.PutOff) }) { Text("Not now") }
            TextButton(onClick = { onAction(TaskConflictAction.Settled(conflict, mine = false)) }) { Text(theirs) }
        },
    )
}

/** Who put it, and what. */
@Composable
private fun Value(who: String, what: String, strong: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ink.Chip).padding(horizontal = 14.dp, vertical = 10.dp).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(who, color = Ink.Muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(0.4f))
        Text(what, color = Ink.Text, fontSize = 15.sp, fontWeight = if (strong) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(0.6f))
    }
}

/** Where a conflict put off waits: [text] says it, a tap asks again. */
@Composable
internal fun ConflictNotice(text: String, modifier: Modifier = Modifier, onChoose: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ink.Chip).clickable(role = Role.Button, onClick = onChoose)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(AppIcons.Warning, null, tint = Ink.Muted, modifier = Modifier.size(18.dp))
        Text(text, color = Ink.Text, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f))
        Text("Choose", color = Ink.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

package me.pallino.ui.tasks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.pallino.logic.tasks.TaskLink
import me.pallino.ui.AppIcons
import me.pallino.ui.notes.rememberLinkOpener
import me.pallino.ui.theme.Ink

/** The address a task's description leads to ([TaskLink]), to open: the GitHub issue the task was made from. */
@Composable
internal fun TaskLinkRow(link: String, modifier: Modifier = Modifier) {
    val open = rememberLinkOpener()
    Row(
        modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = "Open link") { open(link) }.heightIn(min = 48.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(AppIcons.Link, null, tint = Ink.Muted, modifier = Modifier.size(18.dp))
        Text(TaskLink.shown(link), color = Ink.Text, fontSize = 15.sp, textDecoration = TextDecoration.Underline, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

package me.pallino.ui.pool

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.pallino.data.Space
import me.pallino.ui.theme.Ink
import me.pallino.ui.theme.ink

/**
 * The top of the pages side by side, the same on all three: the name of the [page] of [PoolPages] and under it the [space]
 * chosen, in its colours, or with all of them what is [said] of the page (the day, the month, how many notes). [end] is
 * what the page has at the right: the user on the tasks, where the app opens, and the way back to today on the days.
 */
@Composable
internal fun PageHead(
    page: Int, space: Space?, said: String, modifier: Modifier = Modifier, end: @Composable () -> Unit = {},
) = Row(modifier.fillMaxWidth().padding(start = 24.dp, end = 10.dp, top = 14.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Column(Modifier.weight(1f)) {
        Text(
            pageName(page), color = Ink.Text, fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() },
        )
        Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            space?.let { SpaceMark(it, 17.dp) }
            Text(
                space?.name ?: said, color = space?.ink ?: Ink.Muted, fontSize = if (space != null) 16.sp else 15.sp, lineHeight = 24.sp,
                fontWeight = if (space != null) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
    Box(Modifier.padding(top = 2.dp)) { end() }
}

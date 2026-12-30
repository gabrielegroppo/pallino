package me.pallino.ui.pool

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.pallino.data.Space
import me.pallino.ui.theme.Ink
import me.pallino.ui.theme.container

/**
 * The top of the pages, the same on all of them: the [name] of the page, or of the way the tasks are seen, and under it what is
 * [said] of it (the day, the month, how many notes). Of the [space] chosen there is only the colour behind it ([spaceGlow]):
 * its shape is on the line below and on every row. Read aloud, its name is there. [end] is what the page has at the right:
 * on the tasks the way to the days and back, and the user; on the days also the way back to today.
 */
@Composable
internal fun PageHead(
    name: String, space: Space?, said: String, end: @Composable RowScope.() -> Unit = {},
) = Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 10.dp, top = 14.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Column(Modifier.weight(1f)) {
        Text(
            name, color = Ink.Text, fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() },
        )
        Text(
            said, color = Ink.Muted, fontSize = 15.sp, lineHeight = 24.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp).semantics { if (space != null) contentDescription = "${space.name}, $said" },
        )
    }
    Row(Modifier.padding(top = 2.dp), content = end)
}

/** Behind the top of a page the colour of the [space] chosen, which fades until it is the page's where the page begins. */
internal fun Modifier.spaceGlow(space: Space?): Modifier = if (space == null) this else background(Brush.verticalGradient(listOf(space.container, Ink.Surface)))

/** Behind the status bar what the top under it has there ([spaceGlow]), with [gone] of it scrolled away, from 0 to 1. */
internal fun Modifier.spaceGlowAbove(space: Space?, gone: () -> Float = { 0f }): Modifier =
    if (space == null) background(Ink.Surface) else drawBehind { drawRect(lerp(space.container, Ink.Surface, gone().coerceIn(0f, 1f))) }

package me.pallino.ui.pool

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.pallino.data.Space
import me.pallino.ui.AppIcons
import me.pallino.ui.theme.Ink
import me.pallino.ui.theme.container
import me.pallino.ui.theme.ink
import me.pallino.ui.theme.main

/** A place in the bar: its name and its icon. */
private class Place(val name: String, val icon: ImageVector)

/** The places, in the order of the pages of [PoolPages]. The days are not one: they are the tasks, seen another way. */
private val PLACES = listOf(Place("Tasks", AppIcons.ListCheck), Place("Notes", AppIcons.NoteDoc))

/** How much of the bottom of the pages the bar floats over: their last rows leave it free. */
internal val LocalBarRoom = compositionLocalOf { 0.dp }

/** What floats over the pages at their bottom: lighter than the page, with a shadow and, for the dark, a thin edge. [space]: in its colour. */
internal fun Modifier.floats(shape: Shape = CircleShape, space: Space? = null): Modifier =
    shadow(6.dp, shape).background(space?.container ?: Ink.Elevated, shape).border(if (space == null) 1.dp else 1.5.dp, space?.main ?: Ink.Line, shape)

/** The page goes away under the bar, instead of being cut by it. */
internal fun Modifier.fadesUnderBar(): Modifier = background(Brush.verticalGradient(0f to Ink.Surface.copy(alpha = 0f), 0.55f to Ink.Surface.copy(alpha = 0.92f), 1f to Ink.Surface))

/**
 * The two places, beside the button of the spaces, and the lens at their right: it is no place, as it looks in both, so it
 * is on its own. What marks the place one is in follows the finger from a page to the other, in the colour of the [space]
 * chosen. A tap on the place one is already in is [onGo] too.
 */
@Composable
internal fun PoolNavBar(pager: PagerState, space: Space?, onGo: (Int) -> Unit, onSearch: () -> Unit) = Row(
    Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    val mark = space?.container ?: Ink.NeutralContainer
    Row(
        Modifier.weight(1f).floats(PillShape).padding(4.dp).selectableGroup().drawBehind {
            val each = size.width / PLACES.size
            drawRoundRect(mark, Offset(each * (pager.currentPage + pager.currentPageOffsetFraction), 0f), Size(each, size.height), CornerRadius(24.dp.toPx()))
        },
    ) {
        PLACES.forEachIndexed { page, place ->
            val on = page == pager.currentPage
            val ink = if (!on) Ink.Muted else space?.ink ?: Ink.Text
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).selectable(on, role = Role.Tab) { onGo(page) }.heightIn(min = 48.dp).padding(vertical = 4.dp),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(place.icon, null, tint = ink, modifier = Modifier.size(20.dp))
                Text(place.name, color = ink, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    Box(
        Modifier.size(56.dp).floats().clip(CircleShape).clickable(role = Role.Button, onClick = onSearch).semantics { contentDescription = "Search" },
        contentAlignment = Alignment.Center,
    ) { Icon(AppIcons.Search, null, tint = Ink.Text, modifier = Modifier.size(24.dp)) }
}

private val PillShape = RoundedCornerShape(28.dp)

/** At the top of the tasks: seen by the days or in the list. It stands out while they are the days, and a tap goes back. */
@Composable
internal fun TimelineButton(on: Boolean, onClick: () -> Unit) = TopButton(AppIcons.Timeline, "Timeline", onClick, on = on, state = if (on) "On" else "Off")

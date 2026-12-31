package me.pallino.ui.pool

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import me.pallino.data.Space
import me.pallino.data.settings.TaskListLook
import me.pallino.logic.pool.PoolTime
import me.pallino.ui.theme.Appearance
import me.pallino.ui.theme.Ink
import me.pallino.ui.theme.container

/** What goes around a section of the list: a panel its tasks are on ([filled]), or an outline of their cards. */
internal data class Region(val color: Color, val filled: Boolean)

/** The [Region] of a section in [look], or null when its tasks are on cards and nothing is around them. [ink] is its title's colour. */
internal fun regionOf(time: PoolTime?, ink: Color = Ink.Text, space: Space? = null, look: TaskListLook = Appearance.taskList): Region? = when (look) {
    TaskListLook.Cards -> null
    TaskListLook.Sections -> Region(panelOf(time, space), filled = true)
    TaskListLook.Both -> Region(outlineOf(ink), filled = false)
}

/**
 * What a section's tasks have behind them, mixed from the page and the colours of the theme: red for what is late, a neutral
 * that shows more the sooner the others are, and for a project the colour of its [space].
 */
internal fun panelOf(time: PoolTime?, space: Space? = null): Color = when {
    time == PoolTime.Overdue -> lerp(Ink.Surface, Ink.Danger, 0.07f)
    space != null -> lerp(Ink.Surface, space.container, 0.5f)
    else -> lerp(Ink.Surface, Ink.NeutralContainer, if (time == PoolTime.Today) 0.75f else if (time == PoolTime.Tomorrow) 0.5f else 0.28f)
}

/** The outline of a section whose title is in [ink]: the theme's light border, with some of the title's colour when it has one. */
private fun outlineOf(ink: Color): Color = if (ink == Ink.Text) Ink.Handle else lerp(Ink.Handle, ink, 0.4f)

/** Between a region and the edges of the page, and over it. */
private val Side = 8.dp
private val Over = 10.dp

/** Between a region and what is in it: the rows on a panel, the cards in an outline. */
private val Region.inside get() = if (filled) 4.dp else 6.dp

private val Thin = 1.dp

/** Round with the corners of the cards, which are inside. */
private val Corner = 22.dp
private val RegionShape = RoundedCornerShape(Corner)

/** Around a section's title, so that it starts over the boxes of its tasks. */
internal val Region?.titlePadding: PaddingValues
    get() = PaddingValues(start = if (this == null) 24.dp else if (filled) 22.dp else 18.dp, end = 16.dp, top = if (this == null) 16.dp else 12.dp, bottom = 6.dp)

/** A whole section, where its tasks are all there. */
internal fun Modifier.region(region: Region?) = when {
    region == null -> this
    region.filled -> padding(start = Side, end = Side, top = Over).clip(RegionShape).background(region.color)
    else -> padding(start = Side, end = Side, top = Over).border(Thin, region.color, RegionShape)
}

/** A task in a [region]. */
internal fun Modifier.inRegion(region: Region?, last: Boolean) = if (region == null) this else {
    val under = if (region.filled) region.inside else region.inside - TaskCardGap
    padding(start = region.inside, end = region.inside, bottom = if (last) under else 0.dp)
}

/**
 * The start of a [region], with the title of the section [key], which stays at the top of [list] while its tasks go by. The one
 * of [next] pushes it away: there the region ends under the title too. [folded]: the title is all there is.
 */
internal fun Modifier.regionTitle(region: Region?, list: LazyListState, key: String, next: String?, folded: Boolean) = if (region == null) this else
    padding(top = Over).regionPart(region, starts = true) { if (folded) size.height else list.between(key, next)?.let { it - Over.toPx() } }.padding(horizontal = Side).clip(RegionShape)

/** A task of a section in the list, with the region behind it or at its sides, and its end under the [last] one. */
internal fun Modifier.regionRow(region: Region?, last: Boolean) = if (region == null) this else
    regionPart(region, starts = false) { if (last) size.height else null }.padding(horizontal = Side).inRegion(region, last)

/** The part of a region that one item of a list has: each draws its own, cut from the whole. [end] is where it ends, null for further on. */
private fun Modifier.regionPart(region: Region, starts: Boolean, end: DrawScope.() -> Float?) = drawBehind {
    val r = Corner.toPx()
    val line = if (region.filled) 0f else Thin.toPx()
    // the middle of the line, all of it inside
    val left = Side.toPx() + line / 2
    val top = if (starts) line / 2 else -r
    val bottom = end()?.let { it - line / 2 } ?: (size.height + r)
    clipRect {
        drawRoundRect(region.color, Offset(left, top), Size(size.width - 2 * left, bottom - top), CornerRadius(r - line / 2), if (region.filled) Fill else Stroke(line))
    }
}

/** How far the item [next] is under the top of [key], or null while it isn't in sight. */
private fun LazyListState.between(key: String, next: String?): Float? {
    val seen = layoutInfo.visibleItemsInfo
    val from = seen.firstOrNull { it.key == key } ?: return null
    return seen.firstOrNull { it.key == next }?.let { (it.offset - from.offset).toFloat() }
}

/** What a task is on, which says how it is told from the next one: a line on the page or on a panel, none under the last one there, or its card. */
internal enum class RowGround { Page, Panel, PanelEnd, Card }

/** What a task is on: in its section's [region], or out of any (null) as one found is. */
internal fun groundOf(region: Region?, last: Boolean): RowGround = when {
    Appearance.taskList != TaskListLook.Sections -> RowGround.Card
    region == null -> RowGround.Page
    else -> if (last) RowGround.PanelEnd else RowGround.Panel
}

/** Behind a task on this, in its section's [region]. */
internal fun RowGround.color(region: Region?): Color = if (this == RowGround.Card) Ink.Card else region?.color ?: Ink.Surface

/** The shape of a task on this, as a finger touches or moves it. */
internal val RowGround.shape: Shape
    get() = when (this) {
        RowGround.Page -> RectangleShape
        RowGround.Panel, RowGround.PanelEnd -> RoundedCornerShape(12.dp)
        RowGround.Card -> RoundedCornerShape(16.dp)
    }

/** Over and under a card. */
private val TaskCardGap = 3.dp

/** Around a task on [ground]. A card with no [region] keeps away from the edges by itself, its box under the first letter of the title. */
internal fun Modifier.aroundTask(ground: RowGround, region: Region?) =
    if (ground != RowGround.Card) this else padding(horizontal = if (region == null) 12.dp else 0.dp, vertical = TaskCardGap)

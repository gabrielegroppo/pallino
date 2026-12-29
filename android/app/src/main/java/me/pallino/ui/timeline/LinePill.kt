package me.pallino.ui.timeline

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import me.pallino.data.Space
import me.pallino.ui.theme.Ink
import me.pallino.ui.theme.container
import me.pallino.ui.theme.main

/**
 * The colours of a pill: its own ([tint]) and the [pale] one, what it is made of ([base]), what fills it while it goes on, and
 * the [ring] of an event.
 */
internal data class PillLook(val tint: Color, val pale: Color, val base: Color, val filled: Color, val ring: Color? = null) {
    /** The stripes [on] one of its colours, where it has the time in common with one that looks like [other]: pale on full, and the other way round. */
    fun stripes(on: Color, other: PillLook): Color = if (on == tint) other.pale else lerp(on, other.tint, 0.55f)

    /** As it is while another is chosen: [by] so much the colour of the page. */
    fun faded(by: Float) = PillLook(lerp(tint, Ink.Surface, by), lerp(pale, Ink.Surface, by), lerp(base, Ink.Surface, by), lerp(filled, Ink.Surface, by), ring?.let { lerp(it, Ink.Surface, by) })

    companion object {
        fun of(c: Space, faint: Boolean, thin: Boolean) =
            PillLook(c.main, c.container, if (faint) c.container else c.main, if (thin) c.main.copy(alpha = 0.3f).compositeOver(c.container) else c.main)

        fun ofEvent(colour: Color): PillLook {
            val pale = colour.copy(alpha = 0.18f).compositeOver(Ink.Surface)
            return PillLook(colour, pale, pale, colour.copy(alpha = 0.45f).compositeOver(Ink.Surface), ring = colour)
        }
    }
}

/** The minutes [from] to [to] in common with one that looks like [other]; [behind]: it goes on behind this one, and its end is seen. */
internal data class Stripes(val from: Int, val to: Int, val other: PillLook, val behind: Boolean)

/** A pill inside [at], with each minute [down] the page where it is; it is filled down to [filled], if it goes on. */
internal fun DrawScope.pill(at: Rect, look: PillLook, stripes: List<Stripes>, filled: Float?, down: (Int) -> Float) {
    val round = CornerRadius(at.width / 2)
    clipPath(Path().apply { addRoundRect(RoundRect(at, round)) }) {
        drawRect(look.base, at.topLeft, at.size)
        if (filled != null) drawRect(look.filled, at.topLeft, Size(at.width, filled - at.top))
        for (s in stripes) {
            val part = Rect(at.left, down(s.from).coerceAtLeast(at.top), at.right, down(s.to).coerceAtMost(at.bottom))
            if (part.height <= 0f) continue
            // the end of the one behind is as round as it is
            val shape = Path().apply { if (s.behind) addRoundRect(RoundRect(Rect(part.left, minOf(part.top, part.bottom - at.width) - at.width, part.right, part.bottom), round)) else addRect(part) }
            clipPath(shape) {
                clipRect(part.left, part.top, part.right, part.bottom) {
                    slanted(part, look.stripes(look.base, s.other))
                    if (filled != null && filled > part.top) clipRect(part.left, part.top, part.right, minOf(filled, part.bottom)) {
                        drawRect(look.filled, part.topLeft, part.size)
                        slanted(part, look.stripes(look.filled, s.other))
                    }
                }
            }
        }
    }
    if (look.ring != null) {
        val line = 2.dp.toPx()
        drawRoundRect(look.ring, at.topLeft + Offset(line / 2, line / 2), Size(at.width - line, at.height - line), CornerRadius((at.width - line) / 2), Stroke(line))
    }
}

/** What says that the pill [at] is the one chosen: a line around it, clear of the others. */
internal fun DrawScope.outline(at: Rect) {
    val out = at.inflate(4.dp.toPx())
    drawRoundRect(Ink.Surface, out.topLeft, out.size, CornerRadius(out.width / 2))
    val line = at.inflate(3.dp.toPx())
    drawRoundRect(Ink.Accent, line.topLeft, line.size, CornerRadius(line.width / 2), Stroke(2.dp.toPx()))
}

/** What the end of the pill [at] is pulled by, on the colour it is made of: there may be stripes. */
internal fun DrawScope.grip(at: Rect, look: PillLook) {
    val middle = Offset(at.center.x, at.bottom - 8.dp.toPx())
    for ((size, colour) in listOf(Size(22.dp.toPx(), 9.dp.toPx()) to look.base, Size(16.dp.toPx(), 4.dp.toPx()) to if (look.base == look.tint) look.pale else look.tint))
        drawRoundRect(colour, middle - Offset(size.width / 2, size.height / 2), size, CornerRadius(size.height / 2))
}

private fun DrawScope.slanted(part: Rect, colour: Color) {
    val step = 9.dp.toPx()
    var y = part.top
    while (y < part.bottom + part.width) {
        drawLine(colour, Offset(part.left - step, y + step), Offset(part.right + step, y - part.width - step), strokeWidth = 4.dp.toPx())
        y += step
    }
}

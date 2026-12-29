package me.pallino.ui.pool

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import me.pallino.data.Space
import me.pallino.ui.theme.Appearance
import me.pallino.ui.theme.Ink
import me.pallino.ui.theme.ink
import me.pallino.ui.theme.main

/**
 * What is behind one who speaks: the page, with large clouds of the colour of the [space] the tasks go to, which go slowly
 * through each other and swell with the voice ([pulse]). With no space chosen they are of the first [spaces], a cloud each:
 * a task can go to any of them.
 */
@Composable
internal fun VoiceGlow(space: Space?, spaces: List<Space>, pulse: VoicePulse, modifier: Modifier = Modifier) {
    val page = Ink.Surface
    val clouds = cloudsOf(space, spaces)
    Canvas(modifier) { voiceGlow(page, clouds, pulse.time, pulse.loud) }
}

/**
 * The colours of the clouds, each as strong as it is where it is strongest. Those of one space are its own and two near it,
 * or one wouldn't see them go through each other. All of them together stay under what the words on them need to be read, at
 * 4.5:1 in every colour and theme (VoiceGlowTest).
 */
internal fun cloudsOf(space: Space?, spaces: List<Space>): List<Color> {
    val dark = Appearance.dark
    val one = space ?: spaces.singleOrNull()
    val colours = if (one == null && spaces.isNotEmpty()) spaces.take(3).map { it.main } else (one?.main ?: Ink.Accent).let { listOf(it, it.turned(-15f), it.turned(10f)) }
    return colours.mapIndexed { i, it -> if (dark) it.copy(alpha = DEEP[i]) else it.lit().copy(alpha = PALE[i]) }
}

private val DEEP = listOf(0.62f, 0.42f, 0.40f)
private val PALE = listOf(0.52f, 0.38f, 0.34f)

/** The colour a few degrees further round the wheel. */
private fun Color.turned(by: Float) = hsv { h, s, v -> Color.hsv((h + by + 360) % 360, s, v) }

/** The colour as if light went through it: over the light page the deep one would only be grey. */
private fun Color.lit() = hsv { h, s, v -> Color.hsv(h, s * 0.86f, maxOf(v, 0.86f)) }

private inline fun Color.hsv(to: (Float, Float, Float) -> Color): Color {
    val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(toArgb(), it) }
    return to(hsv[0], hsv[1], hsv[2])
}

/** What is written on the clouds, but for the words one says: grey is hard to read on a colour, the space's own ink isn't. */
internal fun inkOnGlow(space: Space?) = when {
    space == null -> Ink.Text.copy(alpha = 0.86f)
    Appearance.dark -> lerp(space.ink, Ink.Text, 0.5f)
    else -> space.ink
}

/**
 * The clouds at a [time] in seconds: the first is the largest and stays high, the others are lower, at the two sides. On a
 * phone on its side high is left, or they would all be over each other.
 */
internal fun DrawScope.voiceGlow(page: Color, clouds: List<Color>, time: Float, loud: Float) {
    drawRect(page)
    val across = size.minDimension
    val along = size.maxDimension
    val wide = max(across, along * 0.55f)
    clouds.forEachIndexed { i, colour ->
        val (x, y, r) = when (i) {
            0 -> Triple(0.46f + 0.34f * sin(time * 0.55f), 0.14f + 0.12f * sin(time * 0.41f + 0.6f), 0.92f)
            1 -> Triple(0.23f + 0.17f * cos(time * 0.47f), 0.56f + 0.18f * sin(time * 0.61f + 2f), 0.62f)
            else -> Triple(0.80f - 0.18f * cos(time * 0.39f + 1f), 0.80f + 0.14f * sin(time * 0.53f + 4f), 0.58f)
        }
        val centre = if (size.width > size.height) Offset(along * y, across * x) else Offset(across * x, along * y)
        val radius = wide * r * (1f + 0.28f * loud)
        // it dies out as a bell does: with a straight line one would see where it ends
        val brush = Brush.radialGradient(
            0f to colour, 0.22f to colour.fades(0.90f), 0.45f to colour.fades(0.60f), 0.68f to colour.fades(0.24f), 0.86f to colour.fades(0.06f), 1f to colour.fades(0f),
            center = centre, radius = radius,
        )
        drawRect(brush)
    }
}

private fun Color.fades(to: Float) = copy(alpha = alpha * to)

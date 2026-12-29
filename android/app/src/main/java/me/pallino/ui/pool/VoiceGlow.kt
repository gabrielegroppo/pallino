package me.pallino.ui.pool

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import me.pallino.ui.theme.Appearance
import me.pallino.ui.theme.Ink

/**
 * What is behind one who speaks: the page, with large clouds of the theme's colour ([Ink.Glow]) which go slowly through each
 * other and swell with the voice ([pulse]). It is one colour, and not the spaces': what is said goes to more than one, and
 * the cards have theirs already.
 */
@Composable
internal fun VoiceGlow(pulse: VoicePulse, modifier: Modifier = Modifier) {
    val page = Ink.Surface
    val clouds = voiceClouds()
    Canvas(modifier) { voiceGlow(page, clouds, pulse.time, pulse.loud) }
}

/**
 * The clouds, each as strong as it is in its middle. All of them together stay under what the words on them need to be
 * read, at 4.5:1 in every theme (VoiceGlowTest).
 */
internal fun voiceClouds(): List<Color> = (if (Appearance.dark) DEEP else PALE).map { Ink.Glow.copy(alpha = it) }

private val DEEP = listOf(0.62f, 0.42f, 0.40f)
private val PALE = listOf(0.70f, 0.52f, 0.48f)

/** What is written small on the clouds: grey is hard to read on a colour. */
internal val softOnGlow get() = Ink.Text.copy(alpha = 0.86f)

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

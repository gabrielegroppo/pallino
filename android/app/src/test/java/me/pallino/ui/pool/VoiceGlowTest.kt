package me.pallino.ui.pool

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import me.pallino.data.Space
import me.pallino.data.settings.AppTheme
import me.pallino.ui.theme.Appearance
import me.pallino.ui.theme.Ink
import me.pallino.ui.theme.Palettes
import me.pallino.data.ThemeMode
import org.junit.After
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The colour behind a voice, drawn small: what is written on it reads wherever the clouds go. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VoiceGlowTest {
    @After fun backToDefaults() {
        Appearance.theme = ThemeMode.System
        Appearance.appTheme = AppTheme.Pallino
    }

    /** One for each colour one can choose, and a few of those made for the spaces after them. */
    private val spaces = List(Palettes.size + 4) { Space("Space $it", it) }

    private fun glow(space: Space?, among: List<Space>, time: Float, loud: Float, w: Int = 36, h: Int = 80): List<Color> {
        val image = ImageBitmap(w, h)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(w.toFloat(), h.toFloat())) { voiceGlow(Ink.Surface, cloudsOf(space, among), time, loud) }
        val pixels = image.toPixelMap()
        return (0 until w step 2).flatMap { x -> (0 until h step 2).map { pixels[x, it] } }.distinct()
    }

    private fun contrast(ink: Color, on: Color): Float {
        val (hi, lo) = listOf(ink.compositeOver(on).luminance(), on.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    @Test fun whatIsWrittenOnItReadsInEveryColourAndTheme() {
        val wrong = mutableListOf<String>()
        for (theme in AppTheme.entries) for (dark in listOf(false, true)) {
            Appearance.appTheme = theme
            Appearance.theme = if (dark) ThemeMode.Dark else ThemeMode.Light
            val pages = spaces.map { it to spaces } + spaces.indices.map { i -> null to List(3) { spaces[(i + it) % spaces.size] } }
            for ((space, among) in pages) {
                val seen = (0..11).flatMap { glow(space, among, it * 3.7f, loud = it % 2f) + glow(space, among, it * 3.7f, loud = it % 2f, w = 80, h = 36) }.distinct()
                val where = "$theme ${if (dark) "dark" else "light"} ${space?.name ?: among.map { it.name }}"
                fun check(what: String, ink: Color, least: Float) = seen.minOf { contrast(ink, it) }.let { if (it < least) wrong += "$what %.2f, $where".format(it) }
                check("text", Ink.Text, 4.5f)
                check("ink", inkOnGlow(space), 4.5f)
                if (space == null) check("dots", Ink.Accent, 3f)
            }
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test fun itMovesAndSwellsWithTheVoice() {
        val still = glow(spaces[0], spaces, time = 0f, loud = 0f)
        assertNotEquals(still, glow(spaces[0], spaces, time = 2f, loud = 0f))
        assertNotEquals(still, glow(spaces[0], spaces, time = 0f, loud = 1f))
    }
}

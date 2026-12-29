package me.pallino.ui.pool

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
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
import me.pallino.data.ThemeMode
import me.pallino.data.settings.AppTheme
import me.pallino.ui.theme.Appearance
import me.pallino.ui.theme.Ink
import me.pallino.ui.theme.WallpaperColours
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
        Appearance.wallpaper = null
    }

    private fun glow(time: Float, loud: Float, w: Int = 36, h: Int = 80): List<Color> {
        val image = ImageBitmap(w, h)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(w.toFloat(), h.toFloat())) { voiceGlow(Ink.Surface, voiceClouds(), time, loud) }
        val pixels = image.toPixelMap()
        return (0 until w).flatMap { x -> (0 until h).map { pixels[x, it] } }.distinct()
    }

    private fun contrast(ink: Color, on: Color): Float {
        val (hi, lo) = listOf(ink.compositeOver(on).luminance(), on.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    @Test fun whatIsWrittenOnItReadsInEveryTheme() {
        val wrong = mutableListOf<String>()
        // the wallpaper's: Material's own colours are made with the same lights and darks as any wallpaper's
        for (wallpaper in listOf(null, WallpaperColours(lightColorScheme(), darkColorScheme()))) for (theme in AppTheme.entries) for (dark in listOf(false, true)) {
            Appearance.wallpaper = wallpaper
            Appearance.appTheme = theme
            Appearance.theme = if (dark) ThemeMode.Dark else ThemeMode.Light
            val seen = (0..23).flatMap { glow(it * 1.9f, loud = it % 2f) + glow(it * 1.9f, loud = it % 2f, w = 80, h = 36) }.distinct()
            fun check(what: String, ink: Color, least: Float) = seen.minOf { contrast(ink, it) }.let { if (it < least) wrong += "$what %.2f, $theme ${if (dark) "dark" else "light"}".format(it) }
            check("text", Ink.Text, 4.5f)
            check("small text", softOnGlow, 4.5f)
            check("dots", Ink.Accent, 3f)
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test fun itMovesAndSwellsWithTheVoice() {
        val still = glow(time = 0f, loud = 0f)
        assertNotEquals(still, glow(time = 2f, loud = 0f))
        assertNotEquals(still, glow(time = 0f, loud = 1f))
    }
}

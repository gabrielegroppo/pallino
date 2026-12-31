package me.pallino.ui.pool

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import me.pallino.data.Space
import me.pallino.data.ThemeMode
import me.pallino.data.settings.AppTheme
import me.pallino.data.settings.TaskListLook
import me.pallino.logic.pool.PoolTime
import me.pallino.ui.theme.Appearance
import me.pallino.ui.theme.Ink
import me.pallino.ui.theme.Palettes
import me.pallino.ui.theme.WallpaperColours
import me.pallino.ui.theme.ink
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PoolRegionTest {
    @After
    fun backToDefaults() {
        Appearance.theme = ThemeMode.System
        Appearance.appTheme = AppTheme.Pallino
        Appearance.wallpaper = null
        Appearance.taskList = TaskListLook.Default
    }

    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    private fun inEveryTheme(check: (String) -> Unit) = AppTheme.entries.forEach { theme ->
        for (mode in listOf(ThemeMode.Light, ThemeMode.Dark)) {
            // Material's own schemes stand for a wallpaper's
            Appearance.wallpaper = WallpaperColours(lightColorScheme(), darkColorScheme())
            Appearance.appTheme = theme
            Appearance.theme = mode
            check("$theme $mode")
        }
    }

    @Test
    fun aTaskIsOnACardOnItsSectionsPanelOrOnACardInAnOutline() {
        Appearance.taskList = TaskListLook.Cards
        assertNull(regionOf(PoolTime.Today))
        assertEquals(RowGround.Card, groundOf(null, last = false))
        Appearance.taskList = TaskListLook.Sections
        val panel = regionOf(PoolTime.Today)!!
        assertEquals(Region(panelOf(PoolTime.Today), filled = true), panel)
        assertEquals(listOf(RowGround.Panel, RowGround.PanelEnd), listOf(false, true).map { groundOf(panel, last = it) })
        assertEquals(RowGround.Page, groundOf(null, last = false)) // one found is in no section
        assertEquals(panel.color, RowGround.Panel.color(panel))
        Appearance.taskList = TaskListLook.Both
        val outline = regionOf(PoolTime.Today)!!
        assertEquals(Region(Ink.Handle, filled = false), outline)
        assertEquals(RowGround.Card, groundOf(outline, last = true))
        assertEquals(Ink.Card, RowGround.Card.color(outline))
        // red for what is late, a project in its colour
        assertNotEquals(outline.color, regionOf(PoolTime.Overdue, Ink.Danger)!!.color)
    }

    @Test
    fun whatIsLateTodayTomorrowAndTheRestAreToldApartInEveryTheme() = inEveryTheme { theme ->
        val panels = listOf(PoolTime.Overdue, PoolTime.Today, PoolTime.Tomorrow, PoolTime.NoDate).map { panelOf(it) }
        assertEquals(theme, 5, (panels + Ink.Surface).toSet().size)
    }

    @Test
    fun aTaskReadsOnEveryPanelInEveryTheme() = inEveryTheme { theme ->
        val spaces = Palettes.indices.map { Space("S", it) }
        val byTime = PoolTime.entries.associateWith { panelOf(it) }
        val bySpace = spaces.associate { it.palette to panelOf(null, it) }
        (byTime + bySpace).forEach { (what, panel) ->
            assertTrue("Text, $what, $theme", contrast(Ink.Text, panel) >= 7f)
            assertTrue("Muted, $what, $theme", contrast(Ink.Muted, panel) >= 4.5f)
            assertTrue("Danger, $what, $theme", contrast(Ink.Danger, panel) >= 4.5f)
        }
        // what is done is among its own, and a project's name is on any day or, as the title, on its own colour
        assertTrue("Faint, $theme", contrast(Ink.Faint, panelOf(PoolTime.Done)) >= 4.5f)
        spaces.forEach { s ->
            byTime.values.forEach { assertTrue("project, palette ${s.palette}, $theme", contrast(s.ink, it) >= 4.5f) }
            assertTrue("title, palette ${s.palette}, $theme", contrast(s.ink, bySpace.getValue(s.palette)) >= 4.5f)
        }
    }
}

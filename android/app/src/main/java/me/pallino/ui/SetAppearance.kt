package me.pallino.ui

import me.pallino.ui.theme.Appearance

/** The theme, light or dark, and the note font chosen in Profile, for all that is drawn from now on. */
internal fun AppUiState.setAppearance() {
    if (Appearance.theme != theme) Appearance.theme = theme
    if (Appearance.appTheme != appTheme) Appearance.appTheme = appTheme
    if (Appearance.noteFont != noteFont) Appearance.noteFont = noteFont
}

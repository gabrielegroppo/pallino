package me.pallino.ui

import me.pallino.ui.theme.Appearance

/** The theme, light or dark, the note font and the look of the list of tasks chosen in Profile, for all that is drawn from now on. */
internal fun AppUiState.setAppearance() {
    if (Appearance.theme != theme) Appearance.theme = theme
    if (Appearance.appTheme != appTheme) Appearance.appTheme = appTheme
    if (Appearance.noteFont != noteFont) Appearance.noteFont = noteFont
    if (Appearance.taskList != taskListLook) Appearance.taskList = taskListLook
}

package me.pallino.ui.pool

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import me.pallino.AppContainer
import me.pallino.ui.AppViewModel
import me.pallino.ui.AskForReminders
import me.pallino.ui.LocalClock
import me.pallino.ui.LocalToday
import me.pallino.ui.ShowMessages
import me.pallino.ui.Toaster
import me.pallino.ui.Toasts
import me.pallino.ui.common.LocalMessages
import me.pallino.ui.setAppearance
import me.pallino.ui.theme.Appearance
import java.time.LocalDate

/**
 * The sheet for a new task and Rambler, with no page under them: what is there is another app
 * ([me.pallino.QuickAddActivity]). [onNoUser]: nobody has said who they are yet, and only the app can ask.
 */
@Composable
internal fun QuickAdd(container: AppContainer, model: PoolViewModel, onClose: () -> Unit, onNoUser: () -> Unit) {
    val appModel: AppViewModel = viewModel(factory = AppViewModel.factory(container))
    val app by appModel.uiState.collectAsStateWithLifecycle()
    val state by model.uiState.collectAsStateWithLifecycle()
    val spoken by model.spoken.collectAsStateWithLifecycle()
    val today by container.today.observeToday().collectAsStateWithLifecycle(LocalDate.now(container.clock))
    val toaster = remember { Toaster() }
    if (app.isLoading || state.isLoading) return
    if (!app.hasUser) return LaunchedEffect(Unit) { onNoUser() }
    app.setAppearance()

    // the sheet goes under the bar at the bottom, and has its colour; over the page dimmed at the top, light icons are read
    val window = LocalActivity.current?.window
    val dark = Appearance.dark
    if (window != null) SideEffect { WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars = !dark }

    AskForReminders(app.needsNotifications, toaster)
    ShowMessages(container.messages, toaster)
    val voice = rememberPoolVoice(
        state.capture.speechLanguage, onProblem = { toaster.show(it) }, onHearing = { model.onAction(PoolAction.Hearing(it)) },
        onHeard = { model.onAction(PoolAction.Said(it)) },
    )
    // asked for before the window is the one in front, as it is when it has just come, the keyboard doesn't open
    val inFront = LocalWindowInfo.current.isWindowFocused
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(inFront) { if (inFront && !voice.on && spoken == null) keyboard?.show() }
    CompositionLocalProvider(LocalClock provides container.clock, LocalToday provides today, LocalMessages provides container.messages) {
        Box(Modifier.fillMaxSize()) {
            NewTasks(state, spoken, model.draft, voice, writes = true, model::onAction, onClose)
            Toasts(toaster, low = false, Modifier.align(Alignment.TopCenter))
        }
    }
}

package me.pallino.ui.github

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import me.pallino.data.ProjectId
import me.pallino.data.SpaceId
import me.pallino.data.github.GitHubCode
import me.pallino.data.github.GitHubConnection
import me.pallino.ui.FilterChoices
import me.pallino.ui.Pill
import me.pallino.ui.notes.rememberLinkOpener
import me.pallino.ui.theme.Ink
import me.pallino.ui.theme.NeutralHeader

/** The GitHub part of Connections ([GitHubViewModel]); the lifecycle boundary. */
@Composable
fun GitHubRoute(factory: ViewModelProvider.Factory) {
    val viewModel: GitHubViewModel = viewModel(factory = factory)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.onAction(GitHubAction.Resumed)
        onPauseOrDispose { viewModel.onAction(GitHubAction.Paused) }
    }
    GitHubSection(state, viewModel::onAction)
}

/**
 * GitHub, in Connections: the account whose assigned issues become tasks. Connecting it with a code, where new issues go,
 * the repositories, disconnecting. Nothing at all on a server that can't.
 */
@Composable
fun GitHubSection(state: GitHubUiState, onAction: (GitHubAction) -> Unit) {
    if (!state.isOffered) return
    val connection = state.connection
    val code = state.code
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("GitHub", color = Ink.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Beside.semantics { heading() })
        when {
            state.isLoading && connection == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Ink.Muted, modifier = Modifier.size(28.dp))
            }
            state.isUnread -> {
                Trouble(state.problem)
                TextButton(onClick = { onAction(GitHubAction.Reload) }) { Text("Try again") }
            }
            code != null -> Waiting(code, state, onAction)
            state.isConnected && connection != null -> Connected(connection, state, onAction)
            else -> NotConnected(state, onAction)
        }
    }
}

@Composable
private fun NotConnected(state: GitHubUiState, onAction: (GitHubAction) -> Unit) {
    Said("The open issues assigned to you become tasks. Complete one and its issue is closed; close the issue and the task is done. Dates and priorities stay in Pallino.")
    Trouble(state.problem ?: state.connection?.trouble())
    if (state.place == null) {
        Said("Issues go to a space on your account with nobody else in it, and there is none yet.")
    } else {
        Destination(state, onAction)
        Main(if (state.connection == null) "Connect GitHub" else "Connect again", enabled = !state.isWorking) { onAction(GitHubAction.Connect) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Waiting(code: GitHubCode, state: GitHubUiState, onAction: (GitHubAction) -> Unit) {
    val context = LocalContext.current
    val openLink = rememberLinkOpener()
    Said("Type this code on GitHub to connect your account:")
    SelectionContainer {
        Text(
            code.text, color = Ink.Text, fontFamily = FontFamily.Monospace, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp,
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Ink.Chip).padding(horizontal = 18.dp, vertical = 12.dp)
                .semantics { contentDescription = "The code for GitHub: ${code.text.toList().joinToString(" ")}" },
        )
    }
    Trouble(state.problem)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // on the phone the browser covers the code: it goes with the user
        Main("Copy and open GitHub") { copyCode(context, code.text); openLink(code.url) }
        TextButton(onClick = { onAction(GitHubAction.Disconnect) }, enabled = !state.isWorking) { Text("Cancel") }
    }
    Text("Waiting for GitHub…", color = Ink.Muted, fontSize = 14.sp, modifier = Beside)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Connected(connection: GitHubConnection, state: GitHubUiState, onAction: (GitHubAction) -> Unit) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    val openLink = rememberLinkOpener()
    Column(Beside.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(connection.login?.let { "Connected as @$it" } ?: "Connected", color = Ink.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(if (state.isLooking) LOOKING else connection.status(state.now, state.zone), color = Ink.Muted, fontSize = 14.sp)
    }
    Trouble(state.problem ?: connection.trouble())
    if (!connection.installed) {
        Said("One step is left: choose on GitHub the repositories whose issues can come here.")
        Main("Choose repositories") { openLink(connection.installUrl) }
    }
    when {
        connection.elsewhere -> Said("New issues go to a space that isn't on this phone.")
        state.place == null -> Trouble("New issues have nowhere to go: they need a space with nobody else in it")
    }
    if (state.spaces.isNotEmpty()) Destination(state, onAction)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = { onAction(GitHubAction.Look) }, enabled = !state.isWorking && !state.isLooking) { Text("Look now") }
        if (connection.installed) TextButton(onClick = { openLink(connection.installUrl) }) { Text("Repositories") }
        TextButton(onClick = { confirming = true }, enabled = !state.isWorking) { Text("Disconnect…", color = Ink.Danger) }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Disconnect GitHub?") },
            text = { Text("Your tasks stay, and no longer follow their issues. Nothing changes on GitHub.") },
            confirmButton = {
                TextButton(onClick = { confirming = false; onAction(GitHubAction.Disconnect) }) { Text("Disconnect", color = Ink.Danger) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } },
        )
    }
}

/** Where new issues go: a space and, when it has any, one of its projects. */
@Composable
private fun Destination(state: GitHubUiState, onAction: (GitHubAction) -> Unit) {
    FilterChoices<SpaceId?>("New issues go to", state.spaces.map { it.name to it.id }, state.place?.space, Ink.Accent, Ink.OnAccent) { id ->
        if (id != null) onAction(GitHubAction.SpaceChosen(id))
    }
    if (state.projects.isNotEmpty()) {
        FilterChoices<ProjectId?>("Project", listOf("None" to null) + state.projects.map { it.name to it.id }, state.place?.project, Ink.Accent, Ink.OnAccent) {
            onAction(GitHubAction.ProjectChosen(it))
        }
    }
}

/** In line with what the cards and the chips have inside. */
private val Beside = Modifier.padding(horizontal = 4.dp)

@Composable
private fun Said(text: String) = Text(text, color = Ink.Muted, fontSize = 15.sp, lineHeight = 21.sp, modifier = Beside)

@Composable
private fun Trouble(text: String?) {
    if (text != null) Text(text, color = Ink.Danger, fontSize = 14.sp, modifier = Beside.semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
private fun Main(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val h = NeutralHeader
    val background: Color = if (enabled) h.strong else h.strong.copy(alpha = 0.4f)
    Pill(onClick = if (enabled) onClick else null, background = background, startPad = 18.dp, endPad = 18.dp) {
        Text(label, color = h.onStrong, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

private fun copyCode(context: Context, code: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("GitHub code", code))
}

package me.pallino.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import me.pallino.ui.common.Messages
import me.pallino.ui.theme.Brand
import me.pallino.ui.theme.Ink

/** Shows a short confirmation at the top of the screen, like the design's toast, with an [action] such as Undo. */
class Toaster {
    var message by mutableStateOf<String?>(null)
        private set
    var key by mutableIntStateOf(0)
        private set
    var action by mutableStateOf<Pair<String, () -> Unit>?>(null)
        private set

    fun show(msg: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
        message = msg
        action = if (actionLabel != null && onAction != null) actionLabel to onAction else null
        key++
    }

    fun hide() {
        message = null
        action = null
    }
}

/** About how many letters a line of it has. */
private const val ONE_LINE = 40

/** What ViewModels say ([Messages]) goes to [toaster], which has it for as long as it takes to read. At the root of what is on the screen. */
@Composable
internal fun ShowMessages(messages: Messages, toaster: Toaster) {
    val message by messages.current.collectAsStateWithLifecycle()
    LaunchedEffect(message) {
        message?.let { m ->
            if (m.action == null) toaster.show(m.text) else toaster.show(m.text, m.action) { messages.act(m.id) }
            messages.shown(m.id)
        }
    }

    LaunchedEffect(toaster.key) {
        if (toaster.message != null) {
            // longer with an action, to reach it, and with two lines, to read them
            delay(if (toaster.action != null) 6000 else if (toaster.message.orEmpty().length > ONE_LINE) 4000 else 2200)
            toaster.hide()
        }
    }
}

/** [toaster]'s message, at the top of the screen or, [low], just above the line at the bottom. */
@Composable
internal fun Toasts(toaster: Toaster, low: Boolean, modifier: Modifier = Modifier) {
    AnimatedVisibility(visible = toaster.message != null, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        ToastBar(toaster.message.orEmpty(), toaster.action, low) { toaster.action?.second?.invoke() }
    }
}

@Composable
private fun ToastBar(message: String, action: Pair<String, () -> Unit>?, low: Boolean, onAction: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().then(
            // [low]: just above the line at the bottom
            if (low) Modifier.navigationBarsPadding().imePadding().padding(start = 16.dp, end = 16.dp, bottom = 92.dp)
            else Modifier.statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 100.dp),
        ),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .shadow(12.dp, RoundedCornerShape(16.dp))
                .background(Ink.Toast, RoundedCornerShape(16.dp))
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(AppIcons.Check, null, tint = Color.White, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(message, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            if (action != null) {
                Text(
                    action.first, color = Brand.Beige, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button, onClick = onAction)
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                )
            }
        }
    }
}

package me.pallino

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import me.pallino.data.logProblem
import me.pallino.ui.pool.PoolViewModel
import me.pallino.ui.pool.QuickAdd
import me.pallino.ui.theme.Appearance
import me.pallino.ui.theme.PallinoTheme

/**
 * A task written at once, over whatever is on the screen: the sheet for it, the keyboard, and nothing else of Pallino. The
 * launcher's shortcut, the widget and other apps open it ([NewTask]). It stays for the next task after one is added; a tap
 * outside the sheet, or Back, is where one was before. The app, if it is open, stays as it was left.
 */
class QuickAddActivity : ComponentActivity() {
    private val container get() = (application as PallinoApp).container
    private val model: PoolViewModel by viewModels { PoolViewModel.factory(container, onlyAdds = true) }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        Appearance.readPhone(this)
        if (savedInstanceState == null) reportUsed()
        setContent {
            PallinoTheme {
                QuickAdd(
                    container, model, onClose = ::finish,
                    onNoUser = {
                        startActivity(NewTask.inTheApp(this))
                        finish()
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        reportUsed()
    }

    override fun onResume() {
        super.onResume()
        // back after midnight: "tomorrow" is another day
        lifecycleScope.launch { container.today.refresh() }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) model.left()
    }

    /** The launcher learns that New task was used, to offer it when it fits (off the main thread: a call to the system). */
    private fun reportUsed() = lifecycleScope.launch(Dispatchers.IO) {
        runCatching { NewTask.reportUsed(applicationContext) }.onFailure { logProblem("reporting the New task shortcut", it) }
    }
}

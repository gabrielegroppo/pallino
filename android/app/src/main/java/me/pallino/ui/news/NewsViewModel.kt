package me.pallino.ui.news

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import me.pallino.AppContainer
import me.pallino.data.news.NewsRepository
import me.pallino.data.news.Release

data class NewsUiState(
    val isOpen: Boolean = false,
    /** The newest first. */
    val releases: List<Release> = emptyList(),
)

sealed interface NewsAction {
    /** The app starts for someone who had it already: what an update brought is shown, once. */
    data object Started : NewsAction
    /** Someone is new here: there is nothing that is new to them. */
    data object Welcomed : NewsAction
    /** Asked for, from where the version is. */
    data object Opened : NewsAction
    data object Closed : NewsAction
}

/** What's new: the page that opens by itself after an update, and from where the version is said. */
class NewsViewModel(private val news: NewsRepository?) : ViewModel() {
    private val state = MutableStateFlow(NewsUiState())
    val uiState: StateFlow<NewsUiState> = state.asStateFlow()
    private var started = false

    fun onAction(action: NewsAction) {
        viewModelScope.launch {
            val news = news ?: return@launch
            when (action) {
                NewsAction.Started -> {
                    if (started) return@launch
                    started = true
                    val releases = news.releases()
                    val newest = releases.firstOrNull()?.mark ?: return@launch
                    val seen = news.seen()
                    if (seen == newest) return@launch
                    // read once closed: an app that is put away before comes back to it
                    if (seen != null || news.wasUpdated()) state.value = NewsUiState(isOpen = true, releases) else news.setSeen(newest)
                }
                NewsAction.Welcomed -> news.releases().firstOrNull()?.let { news.setSeen(it.mark) }
                NewsAction.Opened -> state.value = NewsUiState(isOpen = true, news.releases())
                NewsAction.Closed -> {
                    val newest = state.value.releases.firstOrNull()
                    state.value = state.value.copy(isOpen = false)
                    newest?.let { news.setSeen(it.mark) }
                }
            }
        }
    }

    companion object {
        fun factory(container: AppContainer) = viewModelFactory { initializer { NewsViewModel(container.news) } }
    }
}

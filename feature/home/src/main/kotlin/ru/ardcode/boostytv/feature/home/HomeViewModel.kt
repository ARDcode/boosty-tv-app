package ru.ardcode.boostytv.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ru.ardcode.boostytv.core.domain.repository.PlaybackProgressRepository
import ru.ardcode.boostytv.core.domain.repository.WatchHistory
import ru.ardcode.boostytv.core.domain.usecase.GetHomeFeed
import ru.ardcode.boostytv.core.domain.usecase.GetLiveStreams
import ru.ardcode.boostytv.core.domain.usecase.HomeFeed
import ru.ardcode.boostytv.core.domain.userMessage
import ru.ardcode.boostytv.core.model.Blog
import ru.ardcode.boostytv.core.model.LiveStream
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val getHomeFeed: GetHomeFeed,
    private val getLiveStreams: GetLiveStreams,
    progress: PlaybackProgressRepository,
) : ViewModel() {

    private data class Loaded(
        val feed: HomeFeed? = null,
        val error: String? = null,
        val refresh: RefreshState = RefreshState.Idle,
        /** When [feed] was requested. */
        val requestedAt: Long = 0,
    )

    private val loaded = MutableStateFlow(Loaded())
    private var job: Job? = null
    private var loadedAt = 0L

    private val authors = MutableStateFlow<List<String>>(emptyList())
    private val lives = MutableStateFlow<List<LiveStream>>(emptyList())

    /** Cards are prepared off the main thread; the screen only draws them. */
    val state: StateFlow<HomeUiState> = combine(
        loaded,
        progress.history.onStart { emit(WatchHistory()) },
        lives,
    ) { current, history, lives ->
        when {
            current.feed != null && !current.feed.hasSubscriptions -> HomeUiState.NoSubscriptions
            current.feed != null -> HomeUiState.Content(
                sections = homeSections(current.feed, history, lives, current.requestedAt),
                isComplete = current.feed.isComplete,
                refresh = current.refresh,
            )
            current.error != null -> HomeUiState.Error(current.error)
            else -> HomeUiState.Loading
        }
    }.conflate().flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, HomeUiState.Loading)

    init { refresh() }

    /** A first load fills the page as authors arrive; a later one swaps it in one step. */
    fun refresh() {
        if (loaded.value.refresh == RefreshState.Running) return
        job?.cancel()
        val previous = loaded.value.feed?.takeIf { it.isComplete && it.hasSubscriptions }
        val previousAt = loaded.value.requestedAt
        loaded.value = Loaded(previous, refresh = if (previous != null) RefreshState.Running else RefreshState.Idle,
            requestedAt = previousAt)
        val now = System.currentTimeMillis()
        job = viewModelScope.launch {
            try {
                getHomeFeed.stream { authors.value = it.map(Blog::url) }.collect { feed ->
                    if (previous == null || feed.isComplete) loaded.value = Loaded(feed, requestedAt = now)
                }
                loadedAt = System.currentTimeMillis()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loaded.value = if (previous != null) Loaded(previous, refresh = RefreshState.Failed, requestedAt = previousAt)
                    else Loaded(error = e.userMessage())
            }
        }
    }

    /** Runs while the page is on screen: broadcasts start and end without notice. */
    suspend fun watchLive() = authors.collectLatest { urls ->
        while (urls.isNotEmpty()) {
            lives.value = getLiveStreams(urls)
            delay(LIVE_CHECK_MS)
        }
    }

    /** A TV app stays open for days; yesterday's page is refreshed when it is shown again. */
    fun refreshIfStale(now: Long = System.currentTimeMillis()) {
        if (loadedAt > 0 && now - loadedAt > STALE_AFTER_MS) refresh()
    }

    private companion object {
        const val LIVE_CHECK_MS = 2 * 60_000L
        const val STALE_AFTER_MS = 30 * 60_000L
    }
}

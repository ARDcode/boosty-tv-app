package ru.ardcode.boostytv.feature.blog

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.cachedIn
import androidx.paging.map
import dagger.hilt.android.lifecycle.HiltViewModel
import ru.ardcode.boostytv.core.domain.repository.BlogTag
import ru.ardcode.boostytv.core.domain.repository.BlogRepository
import ru.ardcode.boostytv.core.model.Blog
import ru.ardcode.boostytv.core.model.LiveStream
import ru.ardcode.boostytv.core.domain.repository.LiveRepository
import ru.ardcode.boostytv.core.domain.repository.PlaybackProgressRepository
import ru.ardcode.boostytv.core.domain.userMessage
import ru.ardcode.boostytv.core.ui.component.VideoItem
import ru.ardcode.boostytv.core.ui.component.formatRemaining
import ru.ardcode.boostytv.core.ui.component.toVideoItem
import ru.ardcode.boostytv.core.ui.paging.CursorPagingSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import javax.inject.Inject

data class BlogFilters(val query: String = "", val tag: BlogTag? = null)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class BlogViewModel @Inject constructor(
    private val repository: BlogRepository,
    progress: PlaybackProgressRepository,
    private val liveRepository: LiveRepository,
) : ViewModel() {

    private val _live = MutableStateFlow<LiveStream?>(null)
    /** The broadcast on air now; an announced one is not shown. */
    val live: StateFlow<LiveStream?> = _live.asStateFlow()

    private val watched = progress.unfinished
        .map { videos -> videos.associateBy { it.postId } }
        .onStart { emit(emptyMap()) }
        .distinctUntilChanged()

    private val _blog = MutableStateFlow<Blog?>(null)
    val blog: StateFlow<Blog?> = _blog.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _filters = MutableStateFlow(BlogFilters())
    val filters = _filters.asStateFlow()

    fun filter(value: BlogFilters) { _filters.value = value }
    suspend fun tags(blogUrl: String) = repository.tags(blogUrl)

    /** Drives the pager. Set by [load]; nothing is fetched until it is non-null. */
    private val target = MutableStateFlow<String?>(null)
    private var headerJob: Job? = null

    /**
     * ONE flow instance, created once at construction.
     *
     * The previous version assigned a new Flow to a `var` inside `load()` and
     * exposed it through a getter. That could never work: `collectAsLazyPagingItems`
     * remembers whichever Flow instance it saw during the first composition, and
     * `load()` runs afterwards from a LaunchedEffect. Nothing observed the field,
     * so no recomposition happened, and the screen collected the placeholder
     * `flowOf(PagingData.empty())` for the rest of its life.
     *
     * That is also why it hung on a spinner rather than showing an empty grid:
     * LazyPagingItems starts with refresh = LoadState.Loading, and the no-arg
     * PagingData.empty() carries null load states, which tells the presenter to
     * leave the existing ones alone. Refresh therefore stayed Loading forever.
     *
     * Deriving the pager from a StateFlow keeps the instance stable while still
     * reacting to the blog changing.
     */
    val videos: Flow<PagingData<VideoItem>> = target
        .filterNotNull()
        .combine(filters) { url, filters -> url to filters }
        .flatMapLatest { (blogUrl, filters) ->
            Pager(
                config = PagingConfig(pageSize = 20, prefetchDistance = 10, enablePlaceholders = false),
                pagingSourceFactory = { CursorPagingSource { repository.postsPage(blogUrl, it, filters.query, filters.tag?.id) } },
            ).flow
        }
        .map { page -> page.map { it.toVideoItem() } }
        .cachedIn(viewModelScope)
        // Outside the cache: a new checkpoint redraws the bars, not the list.
        .combine(watched) { page, watched ->
            page.map { item ->
                val video = watched[item.postId] ?: return@map item
                item.copy(progress = video.fraction, remaining = formatRemaining(video.positionMs, video.durationMs))
            }
        }
        .cachedIn(viewModelScope)

    fun load(blogUrl: String) {
        if (target.value == blogUrl && (_blog.value != null || headerJob?.isActive == true)) return
        if (target.value != blogUrl) {
            _blog.value = null
            _live.value = null
            _filters.value = BlogFilters()
        }
        target.value = blogUrl
        loadHeader(blogUrl)
    }

    private fun loadHeader(blogUrl: String) {
        headerJob?.cancel()
        headerJob = viewModelScope.launch {
            _error.value = null
            try {
                _blog.value = repository.blog(blogUrl)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = e.userMessage()
            }
        }
    }

    /** Runs while the page is on screen. A failed check keeps what is shown. */
    suspend fun watchLive(blogUrl: String) {
        while (true) {
            try {
                _live.value = liveRepository.stream(blogUrl)?.takeIf { it.isOnline }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Only decorates the page; the next check may succeed.
            }
            delay(LIVE_CHECK_MS)
        }
    }

    private companion object { const val LIVE_CHECK_MS = 60_000L }

    /** Retry only the header request; the grid retries through Paging's own retry(). */
    fun retryBlog() {
        target.value?.let(::loadHeader)
    }
}

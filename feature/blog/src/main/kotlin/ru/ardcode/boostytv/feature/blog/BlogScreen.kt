package ru.ardcode.boostytv.feature.blog

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.tv.material3.MaterialTheme
import ru.ardcode.boostytv.core.domain.userMessage
import ru.ardcode.boostytv.core.model.Blog
import ru.ardcode.boostytv.core.model.LiveStream
import ru.ardcode.boostytv.core.ui.component.Backdrop
import ru.ardcode.boostytv.core.ui.component.EmptyState
import ru.ardcode.boostytv.core.ui.component.ErrorState
import ru.ardcode.boostytv.core.ui.component.PinFocusToStart
import ru.ardcode.boostytv.core.ui.component.Pulse
import ru.ardcode.boostytv.core.ui.component.ReturnFocusAfterPanel
import ru.ardcode.boostytv.core.ui.component.SkeletonCards
import ru.ardcode.boostytv.core.ui.component.VideoCard
import ru.ardcode.boostytv.core.ui.component.VideoCardWidth
import ru.ardcode.boostytv.core.ui.component.VideoItem
import ru.ardcode.boostytv.core.ui.component.rememberFocusMemory
import ru.ardcode.boostytv.core.ui.component.toVideoItem
import ru.ardcode.boostytv.core.ui.theme.Overscan

private const val COLUMNS = 4
private const val GRID = "grid"
private val Spacing = 18.dp
private val RowGap = 24.dp
/**
 * Where the first row of videos lies under the header and filters. Every
 * focused row is kept there: the author stays visible until the first Down,
 * and afterwards the previous row is visible in the same place.
 */
private val FirstRowTop = Overscan.Vertical + BlogHeaderHeight + RowGap + FilterBarHeight + RowGap
private val CoverWidth = 620.dp
private val CoverHeight = 300.dp

@Composable
fun BlogScreen(
    blogUrl: String,
    onVideoClick: (blogUrl: String, postId: String) -> Unit,
    viewModel: BlogViewModel = hiltViewModel(),
) {
    LaunchedEffect(blogUrl) { viewModel.load(blogUrl) }

    val blog by viewModel.blog.collectAsStateWithLifecycle()
    val headerError by viewModel.error.collectAsStateWithLifecycle()
    val filters by viewModel.filters.collectAsStateWithLifecycle()
    val videos = viewModel.videos.collectAsLazyPagingItems()
    val stream by viewModel.live.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(blogUrl, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.watchLive(blogUrl) }
    }

    var panel by remember { mutableStateOf<FilterPanel?>(null) }
    val searchFocus = remember { FocusRequester() }
    val tagsFocus = remember { FocusRequester() }
    fun close() { panel = null }
    ReturnFocusAfterPanel(when (panel) {
        FilterPanel.Search -> searchFocus
        FilterPanel.Tags -> tagsFocus
        null -> null
    })

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val error = headerError
        if (error != null && videos.itemCount == 0) {
            ErrorState(detail = error, onRetry = { viewModel.retryBlog(); videos.retry() })
        } else {
            BlogGrid(blogUrl, blog, stream, filters, videos, onVideoClick, { panel = it },
                { viewModel.filter(BlogFilters()); runCatching { searchFocus.requestFocus() } },
                searchFocus, tagsFocus)
        }
        when (panel) {
            FilterPanel.Search -> SearchPanel(filters.query,
                onSearch = { viewModel.filter(filters.copy(query = it)); close() }, onDismiss = ::close)
            FilterPanel.Tags -> TagsPanel(filters.tag, { viewModel.tags(blogUrl) },
                onSelect = { viewModel.filter(filters.copy(tag = it)); close() }, onDismiss = ::close)
            null -> Unit
        }
    }
}

@Composable
private fun BlogGrid(
    blogUrl: String,
    blog: Blog?,
    stream: LiveStream?,
    filters: BlogFilters,
    videos: LazyPagingItems<VideoItem>,
    onVideoClick: (String, String) -> Unit,
    onOpenPanel: (FilterPanel) -> Unit,
    onReset: () -> Unit,
    searchFocus: FocusRequester,
    tagsFocus: FocusRequester,
) {
    val gridState = rememberLazyGridState()
    val memory = rememberFocusMemory()
    val target = remember { FocusRequester() }
    val restoreKey = remember { memory.pendingIn(GRID) }
    val refresh = videos.loadState.refresh
    val live = remember(stream) { stream?.toVideoItem(author = "") }.takeIf { filters == BlogFilters() }
    val card: @Composable (VideoItem, Boolean) -> Unit = { video, isFirst ->
        VideoCard(
            item = video, showAuthor = false,
            onClick = { onVideoClick(video.blogUrl, video.postId) },
            modifier = Modifier
                .then(if (video.key == restoreKey || (restoreKey == null && isFirst))
                    Modifier.focusRequester(target) else Modifier)
                .onFocusChanged { if (it.isFocused) memory.onFocused(GRID, video.key) },
        )
    }
    val hasVideos = videos.itemCount > 0

    // Open on the videos, or on the one that was just watched. Only once: a
    // changed filter leaves focus on the filter.
    if (hasVideos || live != null) LaunchedEffect(Unit) {
        if (memory.current == null || memory.pending != null) {
            withFrameNanos { }
            runCatching { target.requestFocus() }
        }
    }
    LaunchedEffect(filters) { if (memory.pending == null && memory.current != null) gridState.scrollToItem(0) }

    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopEnd) {
        Backdrop(blog?.coverUrl, CoverWidth, Modifier.width(CoverWidth).height(CoverHeight).graphicsLayer {
            // The cover leaves with the header instead of staying behind the grid.
            translationY = if (gridState.firstVisibleItemIndex == 0) -gridState.firstVisibleItemScrollOffset.toFloat()
                else -size.height
        }, settleMillis = 0)
    }

    PinFocusToStart(FirstRowTop) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(COLUMNS),
            horizontalArrangement = Arrangement.spacedBy(Spacing),
            verticalArrangement = Arrangement.spacedBy(RowGap),
            contentPadding = PaddingValues(horizontal = Overscan.Horizontal, vertical = Overscan.Vertical),
            modifier = Modifier.fillMaxSize(),
        ) {
            // The header scrolls with the videos, leaving the entire TV viewport
            // available to the grid when navigating down with the remote.
            wide("header") { BlogHeader(blog, blogUrl, isLive = stream != null) }
            wide("filters") { BlogFilterBar(filters, hasVideos && refresh is LoadState.Loading, onOpenPanel, onReset, searchFocus, tagsFocus) }

            if (refresh is LoadState.Error) wide("refresh_error") {
                ErrorState(title = "Не удалось загрузить видео", detail = refresh.error.userMessage(),
                    onRetry = { videos.retry() }, modifier = Modifier.height(240.dp))
            } else if (!hasVideos && live == null) wide("empty") {
                if (refresh is LoadState.Loading) Pulse { SkeletonCards(COLUMNS, VideoCardWidth, Spacing) }
                else EmptyState(
                    title = if (filters == BlogFilters()) "Пока нет видео" else "Видео не найдены",
                    detail = if (filters == BlogFilters()) "Здесь появятся видеопубликации автора."
                        else "Измените запрос или выберите другой тег.",
                    modifier = Modifier.height(240.dp),
                )
            }
            // First among the videos, and not part of a search through recordings.
            if (live != null) item(key = live.key, contentType = "video") { card(live, true) }
            items(
                count = videos.itemCount,
                key = { index -> videos.peek(index)?.postId ?: "placeholder_$index" },
                contentType = { "video" },
            ) { index ->
                val video = videos[index]
                if (video != null) card(video, index == 0 && live == null)
            }
            when (videos.loadState.append) {
                is LoadState.Loading -> wide("append") { Pulse { SkeletonCards(COLUMNS, VideoCardWidth, Spacing) } }
                is LoadState.Error -> wide("append_error") {
                    ErrorState(detail = "Не удалось загрузить следующие публикации.",
                        onRetry = { videos.retry() }, modifier = Modifier.height(240.dp))
                }
                else -> Unit
            }
        }
    }
}

private fun LazyGridScope.wide(key: String, content: @Composable () -> Unit) =
    item(key = key, span = { GridItemSpan(maxLineSpan) }, contentType = key) { content() }

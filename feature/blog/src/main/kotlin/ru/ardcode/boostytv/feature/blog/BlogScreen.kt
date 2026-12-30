package ru.ardcode.boostytv.feature.blog

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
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
import ru.ardcode.boostytv.core.ui.component.EmptyState
import ru.ardcode.boostytv.core.ui.component.ErrorState
import ru.ardcode.boostytv.core.ui.component.ReturnFocusAfterPanel
import ru.ardcode.boostytv.core.ui.component.VideoItem
import ru.ardcode.boostytv.core.ui.component.rememberFocusMemory
import ru.ardcode.boostytv.core.ui.component.toVideoItem
import ru.ardcode.boostytv.core.ui.shelf.Shelf
import ru.ardcode.boostytv.core.ui.shelf.ShelfCard
import ru.ardcode.boostytv.core.ui.shelf.ShelvesView
import ru.ardcode.boostytv.core.ui.shelf.loadingShelf
import ru.ardcode.boostytv.core.ui.shelf.requestFocusFromShelves
import ru.ardcode.boostytv.core.ui.theme.Overscan

private const val COLUMNS = 4
private const val GRID = "grid"
private const val RETRY = "retry"
private val RowGap = 24.dp
private val FilterGap = 14.dp
/**
 * Where the first row of videos lies under the header and filters. Every
 * focused row is kept there: the author stays visible until the first Down,
 * and afterwards the previous row is visible in the same place.
 */
private fun firstRowTop(blog: Blog?) = Overscan.Vertical + blogHeaderHeight(blog) + FilterGap + FilterBarHeight + RowGap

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
    val compose = LocalView.current
    val refresh = videos.loadState.refresh
    // First among the videos, and not part of a search through recordings.
    val live = remember(stream) { stream?.toVideoItem(author = "") }.takeIf { filters == BlogFilters() }
    val hasVideos = videos.itemCount > 0
    val isEmpty = !hasVideos && live == null
    val top = firstRowTop(blog)
    var grid by remember { mutableStateOf<ShelvesView?>(null) }
    // Read only while drawing: moving the header composes nothing.
    val scrolled = remember { mutableFloatStateOf(0f) }

    when {
        refresh is LoadState.Error -> ErrorState(title = "Не удалось загрузить видео", detail = refresh.error.userMessage(),
            onRetry = { videos.retry() }, modifier = Modifier.padding(top = top).height(240.dp))
        isEmpty && refresh !is LoadState.Loading -> EmptyState(
            title = if (filters == BlogFilters()) "Пока нет видео" else "Видео не найдены",
            detail = if (filters == BlogFilters()) "Здесь появятся видеопубликации автора."
                else "Измените запрос или выберите другой тег.",
            modifier = Modifier.padding(top = top).height(240.dp),
        )
        else -> {
            val append = videos.loadState.append
            val snapshot = videos.itemSnapshotList
            val shelves = remember(snapshot, live, append) { shelves(listOfNotNull(live) + snapshot.items, append) }
            VideoGrid(
                shelves, with(LocalDensity.current) { top.roundToPx() }, filters,
                onClick = { card ->
                    if (card is ShelfCard.Video) onVideoClick(card.item.blogUrl, card.item.postId) else videos.retry()
                },
                // Reading a video near the end is what loads the next page.
                onRow = { row -> if (hasVideos) videos[((row + 2) * COLUMNS).coerceAtMost(videos.itemCount - 1)] },
                onExitUp = { searchFocus.requestFocusFromShelves(compose) },
                onScroll = { scrolled.floatValue = it },
                onGrid = { grid = it },
            )
        }
    }

    // The header leaves with the first row, so that the videos have the whole screen.
    Column(
        Modifier.fillMaxWidth().graphicsLayer { translationY = if (grid != null) -scrolled.floatValue else 0f }
            .padding(horizontal = Overscan.Horizontal).padding(top = Overscan.Vertical)
            // The videos are not part of Compose, and its focus search does not look into them.
            .onPreviewKeyEvent {
                it.key == Key.DirectionDown && it.type == KeyEventType.KeyDown && grid?.requestFocus() == true
            },
        verticalArrangement = Arrangement.spacedBy(FilterGap),
    ) {
        BlogHeader(blog, blogUrl, isLive = stream != null)
        BlogFilterBar(filters, hasVideos && refresh is LoadState.Loading, onOpenPanel, onReset, searchFocus, tagsFocus)
    }
}

private fun shelves(videos: List<VideoItem>, append: LoadState): List<Shelf> {
    val rows = videos.chunked(COLUMNS).mapIndexed { index, row ->
        Shelf("row:$index", row.map { ShelfCard.Video(it, showAuthor = false) })
    }
    return when {
        rows.isEmpty() || append is LoadState.Loading -> rows + loadingShelf("loading", COLUMNS)
        append is LoadState.Error -> rows + Shelf(RETRY, listOf(ShelfCard.More("Повторить загрузку")))
        else -> rows
    }
}

/** [onGrid] receives the view for as long as it is shown. */
@Composable
private fun VideoGrid(
    shelves: List<Shelf>,
    firstRowTop: Int,
    filters: BlogFilters,
    onClick: (ShelfCard) -> Unit,
    onRow: (Int) -> Unit,
    onExitUp: () -> Unit,
    onScroll: (Float) -> Unit,
    onGrid: (ShelvesView?) -> Unit,
) {
    val memory = rememberFocusMemory()
    var isOpened by remember { mutableStateOf(false) }
    var view by remember { mutableStateOf<ShelvesView?>(null) }
    AndroidView(
        factory = { context -> ShelvesView(context, COLUMNS).also { view = it; onGrid(it) } },
        update = { grid ->
            grid.onExitUp = onExitUp
            grid.onScroll = onScroll
            grid.onClick = { _, card -> onClick(card) }
            grid.onFocused = { shelf, card ->
                memory.onFocused(GRID, card.key)
                onRow(shelf.id.substringAfter(':').toIntOrNull() ?: 0)
            }
            grid.pinTop = firstRowTop
            val opensNow = !isOpened && !shelves.first().isLoading
            // Open on the videos, or on the one that was just watched. Only once: a
            // changed filter leaves focus on the filter.
            val returnTo = if (opensNow) memory.pending?.item else null
            val row = returnTo?.let { key -> shelves.firstOrNull { shelf -> shelf.cards.any { it.key == key } } }
            grid.submit(shelves, if (row != null) row.id to returnTo else null)
            if (opensNow) {
                isOpened = true
                if (memory.current == null || memory.pending != null) grid.takeFocus()
            }
        },
        onRelease = { view = null; onGrid(null) },
        // A layer of its own: movement in the rows would redraw the header too.
        modifier = Modifier.fillMaxSize().graphicsLayer(),
    )
    val shown = remember { filters }
    LaunchedEffect(filters) { if (filters != shown) view?.rewind() }
}

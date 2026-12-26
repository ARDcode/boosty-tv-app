package ru.ardcode.boostytv.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.tv.material3.MaterialTheme
import ru.ardcode.boostytv.core.ui.component.AuthorAvatar
import ru.ardcode.boostytv.core.ui.component.AuthorTile
import ru.ardcode.boostytv.core.ui.component.Backdrop
import ru.ardcode.boostytv.core.ui.component.BoostyBrand
import ru.ardcode.boostytv.core.ui.component.EmptyState
import ru.ardcode.boostytv.core.ui.component.ErrorState
import ru.ardcode.boostytv.core.ui.component.FocusMemory
import ru.ardcode.boostytv.core.ui.component.FocusRow
import ru.ardcode.boostytv.core.ui.component.FocusedCardTop
import ru.ardcode.boostytv.core.ui.component.MoreCard
import ru.ardcode.boostytv.core.ui.component.PillButton
import ru.ardcode.boostytv.core.ui.component.PinFocusToStart
import ru.ardcode.boostytv.core.ui.component.SignOutDialog
import ru.ardcode.boostytv.core.ui.component.SkeletonRow
import ru.ardcode.boostytv.core.ui.component.VideoCard
import ru.ardcode.boostytv.core.ui.component.VideoItem
import ru.ardcode.boostytv.core.ui.component.rememberFocusMemory
import ru.ardcode.boostytv.core.ui.theme.Overscan

private val HeroHeight = 236.dp
private val BackdropWidth = 560.dp

@Composable
fun HomeScreen(
    onVideoClick: (blogUrl: String, postId: String) -> Unit,
    onBlogClick: (String) -> Unit,
    onSignOut: () -> Unit,
    signingOut: Boolean = false,
    signOutError: String? = null,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showSignOut by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshIfStale()
        onPauseOrDispose { }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.watchLive() }
    }
    HomeLayout(state, onVideoClick, onBlogClick, { showSignOut = true }, viewModel::refresh)
    if (showSignOut) SignOutDialog(
        onConfirm = onSignOut, onDismiss = { showSignOut = false },
        inProgress = signingOut, error = signOutError,
    )
}

@Composable
fun HomeLayout(
    state: HomeUiState,
    onVideoClick: (blogUrl: String, postId: String) -> Unit,
    onBlogClick: (String) -> Unit,
    onSignOut: () -> Unit,
    onRefresh: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        when (state) {
            is HomeUiState.Loading -> Column {
                Spacer(Modifier.height(HeroHeight))
                SkeletonRow()
                Spacer(Modifier.height(24.dp))
                SkeletonRow()
            }
            is HomeUiState.Error -> ErrorState(detail = state.message, onRetry = onRefresh)
            is HomeUiState.NoSubscriptions -> EmptyState(
                title = "Здесь будут ваши авторы",
                detail = "Подпишитесь на авторов на boosty.to — их видео появятся на вашем ТВ.",
            )
            is HomeUiState.Content -> if (state.sections.none { it is HomeSection.Videos } && state.isComplete) {
                EmptyState(title = "Видео ещё впереди", detail = "Новые видеопубликации ваших авторов появятся здесь.")
            } else {
                HomeContent(state, onVideoClick, onBlogClick)
            }
        }
        TopBar(state, onRefresh, onSignOut)
    }
}

@Composable
private fun TopBar(state: HomeUiState, onRefresh: () -> Unit, onSignOut: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Overscan.Horizontal, vertical = Overscan.Vertical),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BoostyBrand(Modifier.weight(1f))
        if (state is HomeUiState.Content || state is HomeUiState.NoSubscriptions) {
            val label = when ((state as? HomeUiState.Content)?.refresh) {
                RefreshState.Running -> "Обновляем…"
                RefreshState.Failed -> "Не удалось обновить"
                else -> "Обновить"
            }
            PillButton(label, onRefresh, icon = Icons.Default.Refresh)
        }
        // Nothing else can take focus while loading, and "sign out" must not be
        // what a first, impatient press lands on.
        if (state !is HomeUiState.Loading) {
            PillButton("Выйти", onSignOut, icon = Icons.AutoMirrored.Filled.ExitToApp)
        }
    }
}

@Composable
private fun HomeContent(
    state: HomeUiState.Content,
    onVideoClick: (String, String) -> Unit,
    onBlogClick: (String) -> Unit,
) {
    val memory = rememberFocusMemory()
    // Read only inside the hero, so moving focus does not recompose the rows.
    val focused = remember { mutableStateOf<VideoItem?>(null) }
    val initial = remember(state.sections) { state.initialVideo(memory) }

    Box(Modifier.fillMaxWidth().height(HeroHeight + 40.dp)) {
        HeroBackdrop({ focused.value ?: initial }, Modifier.align(Alignment.TopEnd))
        HeroText({ focused.value ?: initial },
            Modifier.align(Alignment.TopStart).padding(start = Overscan.Horizontal, top = 88.dp)
                .width(470.dp).height(HeroHeight - 88.dp - 22.dp))
    }
    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height(HeroHeight))
        Rows(state, memory, { focused.value = it }, onVideoClick, onBlogClick, Modifier.weight(1f))
    }
}

/** The card the page opens on: the one to return to, else the first. */
private fun HomeUiState.Content.initialVideo(memory: FocusMemory): VideoItem? {
    val videos = sections.filterIsInstance<HomeSection.Videos>()
    val key = memory.current
    return videos.firstOrNull { it.id == key?.group }?.items?.firstOrNull { it.key == key?.item }
        ?: videos.firstOrNull()?.items?.firstOrNull()
}

@Composable
private fun HeroBackdrop(item: () -> VideoItem?, modifier: Modifier) {
    Backdrop(item()?.imageUrl, BackdropWidth, modifier.width(BackdropWidth).height(HeroHeight + 40.dp))
}

@Composable
private fun Rows(
    state: HomeUiState.Content,
    memory: FocusMemory,
    onVideoFocused: (VideoItem) -> Unit,
    onVideoClick: (String, String) -> Unit,
    onBlogClick: (String) -> Unit,
    modifier: Modifier,
) {
    val listState = rememberLazyListState()
    // A row can appear above the saved position ("Продолжить просмотр" after the
    // first video), so return to the row by name rather than by index.
    val restoreTo = remember {
        memory.pending?.let { key -> state.sections.indexOfFirst { it.id == key.group } } ?: -1
    }
    LaunchedEffect(Unit) { if (restoreTo >= 0) listState.scrollToItem(restoreTo) }
    // The remembered card is gone, for example a finished video: start from the top.
    val lost = remember {
        memory.pending?.let { key ->
            state.sections.none { section ->
                section.id == key.group && when (section) {
                    is HomeSection.Videos -> section.items.any { it.key == key.item } ||
                        (section.author != null && key.item == MORE)
                    is HomeSection.Authors -> section.items.any { it.blogUrl == key.item }
                }
            }
        } == true
    }
    if (lost) remember { memory.forget() }

    // Broadcasts are found a moment after the page opens and go on top of it.
    // Show them, unless the viewer is already on the way somewhere.
    val hasLive = state.sections.firstOrNull()?.id == LIVE_SECTION
    var hadLive by remember { mutableStateOf(hasLive) }
    LaunchedEffect(hasLive) {
        if (hasLive && !hadLive && !memory.hasMoved) {
            memory.forget()
            listState.scrollToItem(0)
        }
        hadLive = hasLive
    }

    PinFocusToStart(FocusedCardTop) {
        LazyColumn(
            state = listState, modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(22.dp),
            // Room for the last row to reach the same place as the others.
            contentPadding = PaddingValues(bottom = 112.dp),
        ) {
            items(state.sections, key = { it.id }, contentType = { it::class }) { section ->
                val isFirst = section === state.sections.first()
                when (section) {
                    is HomeSection.Videos -> VideoSection(section, memory, isFirst, onVideoFocused, onVideoClick, onBlogClick)
                    is HomeSection.Authors -> FocusRow(
                        key = section.id, title = "Авторы", items = section.items, itemKey = { it.blogUrl },
                        memory = memory, takesInitialFocus = isFirst, spacing = 14.dp,
                    ) { author, tile ->
                        AuthorTile(author.name, author.avatarUrl, { onBlogClick(author.blogUrl) }, tile, author.isLive)
                    }
                }
            }
            if (!state.isComplete) item(key = "loading") { SkeletonRow() }
        }
    }
}

private const val MORE = "more"

@Composable
private fun VideoSection(
    section: HomeSection.Videos,
    memory: FocusMemory,
    takesInitialFocus: Boolean,
    onVideoFocused: (VideoItem) -> Unit,
    onVideoClick: (String, String) -> Unit,
    onBlogClick: (String) -> Unit,
) {
    val author = section.author
    // Null stands for the closing "all videos" tile.
    val tiles: List<VideoItem?> = remember(section) { if (author != null) section.items + null else section.items }
    FocusRow(
        key = section.id, title = section.title, items = tiles, itemKey = { it?.key ?: MORE },
        memory = memory, takesInitialFocus = takesInitialFocus,
        onFocused = { if (it != null) onVideoFocused(it) },
        leading = author?.let { { AuthorAvatar(it.name, it.avatarUrl, size = 26.dp) } },
    ) { item, tile ->
        if (item != null) VideoCard(item, { onVideoClick(item.blogUrl, item.postId) }, tile, showAuthor = author == null)
        else if (author != null) MoreCard("Все видео", { onBlogClick(author.blogUrl) }, tile)
    }
}

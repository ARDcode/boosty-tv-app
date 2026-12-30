package ru.ardcode.boostytv.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import ru.ardcode.boostytv.core.ui.component.BoostyBrand
import ru.ardcode.boostytv.core.ui.component.EmptyState
import ru.ardcode.boostytv.core.ui.component.ErrorState
import ru.ardcode.boostytv.core.ui.component.PillButton
import ru.ardcode.boostytv.core.ui.component.SignOutDialog
import ru.ardcode.boostytv.core.ui.component.rememberFocusMemory
import ru.ardcode.boostytv.core.ui.shelf.Shelf
import ru.ardcode.boostytv.core.ui.shelf.ShelfCard
import ru.ardcode.boostytv.core.ui.shelf.requestFocusFromShelves
import ru.ardcode.boostytv.core.ui.theme.Overscan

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
    val topBar = remember { FocusRequester() }
    val compose = LocalView.current
    var page by remember { mutableStateOf<HomePageView?>(null) }
    Box(Modifier.fillMaxSize()) {
        val shelves = remember(state) {
            when (state) {
                is HomeUiState.Loading -> LoadingShelves
                is HomeUiState.Content -> state.shelves()
                    .takeIf { !state.isComplete || state.sections.any { it is HomeSection.Videos } }
                else -> null
            }
        }
        if (shelves != null) HomePage(shelves, onVideoClick, onBlogClick,
            onExitUp = { topBar.requestFocusFromShelves(compose) }, onPage = { page = it })
        else when (state) {
            is HomeUiState.Error -> ErrorState(detail = state.message, onRetry = onRefresh)
            is HomeUiState.NoSubscriptions -> EmptyState(
                title = "Здесь будут ваши авторы",
                detail = "Подпишитесь на авторов на boosty.to — их видео появятся на вашем ТВ.",
            )
            else -> EmptyState(title = "Видео ещё впереди", detail = "Новые видеопубликации ваших авторов появятся здесь.")
        }
        TopBar(state, onRefresh, onSignOut, topBar, onDown = { page?.shelves?.requestFocus() == true })
    }
}

@Composable
private fun TopBar(
    state: HomeUiState,
    onRefresh: () -> Unit,
    onSignOut: () -> Unit,
    focus: FocusRequester,
    onDown: () -> Boolean,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Overscan.Horizontal, vertical = Overscan.Vertical)
            // The rows are not part of Compose, and its focus search does not look into them.
            .onPreviewKeyEvent { it.key == Key.DirectionDown && it.type == KeyEventType.KeyDown && onDown() },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BoostyBrand(Modifier.weight(1f))
        if (state is HomeUiState.Content || state is HomeUiState.NoSubscriptions) {
            val label = when ((state as? HomeUiState.Content)?.refresh) {
                RefreshState.Running -> "Обновляем…"
                RefreshState.Failed -> "Не удалось обновить"
                else -> "Обновить"
            }
            PillButton(label, onRefresh, Modifier.focusRequester(focus), icon = Icons.Default.Refresh)
        }
        // Nothing else can take focus while loading, and "sign out" must not be
        // what a first, impatient press lands on.
        if (state !is HomeUiState.Loading) {
            PillButton("Выйти", onSignOut, icon = Icons.AutoMirrored.Filled.ExitToApp)
        }
    }
}

/** The rows and the header above them. [onPage] receives the view for as long as it is shown. */
@Composable
private fun HomePage(
    shelves: List<Shelf>,
    onVideoClick: (String, String) -> Unit,
    onBlogClick: (String) -> Unit,
    onExitUp: () -> Unit,
    onPage: (HomePageView?) -> Unit,
) {
    val memory = rememberFocusMemory()
    AndroidView(
        factory = { context ->
            HomePageView(context).apply {
                onFocused = { shelf, card -> if (!shelf.isLoading) memory.onFocused(shelf.id, card.key) }
                onPage(this)
            }
        },
        update = { page ->
            page.shelves.onExitUp = onExitUp
            page.shelves.onClick = { shelf, card ->
                when (card) {
                    is ShelfCard.Video -> onVideoClick(card.item.blogUrl, card.item.postId)
                    is ShelfCard.Author -> onBlogClick(card.blogUrl)
                    is ShelfCard.More -> shelf.id.removePrefix(AUTHOR_SECTION).let(onBlogClick)
                    is ShelfCard.Loading -> Unit
                }
            }
            page.show(shelves, memory)
        },
        onRelease = { onPage(null) },
        // A layer of its own: movement in the rows would redraw the buttons above them too.
        modifier = Modifier.fillMaxSize().graphicsLayer(),
    )
}

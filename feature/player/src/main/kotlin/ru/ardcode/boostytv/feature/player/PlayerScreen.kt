package ru.ardcode.boostytv.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.ardcode.boostytv.core.ui.component.BusyIndicator
import ru.ardcode.boostytv.core.ui.component.EmptyState
import ru.ardcode.boostytv.core.ui.component.ErrorState

@Composable
fun PlayerScreen(
    blogUrl: String,
    postId: String,
    viewModel: PlayerViewModel = hiltViewModel(),
) {
    LaunchedEffect(blogUrl, postId) { viewModel.load(blogUrl, postId) }

    val state by viewModel.state.collectAsStateWithLifecycle()

    // Black from the first frame, so that nothing but the video is ever lit.
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (val current = state) {
            is PlayerUiState.Loading -> BusyIndicator(Modifier.align(Alignment.Center))

            is PlayerUiState.Locked -> EmptyState(
                title = current.title,
                detail = if (current.isLive) "Для просмотра эфира нужна подписка на этого автора. Оформить её можно на boosty.to."
                    else "Это видео доступно на другом уровне подписки. Изменить подписку можно на boosty.to.",
            )

            is PlayerUiState.Unplayable -> EmptyState(title = current.title, detail = current.reason)

            is PlayerUiState.Failed -> ErrorState(
                detail = current.message,
                onRetry = { viewModel.load(blogUrl, postId) },
            )

            is PlayerUiState.Ready -> VideoSurface(
                state = current,
                onProgress = { position, duration -> viewModel.onProgress(current, position, duration) },
                onEnded = { viewModel.onPlaybackEnded(current) },
                // Links are short-lived: a retry needs new ones, not the same list again.
                onRetry = { viewModel.load(blogUrl, postId) },
            )
        }
    }
}

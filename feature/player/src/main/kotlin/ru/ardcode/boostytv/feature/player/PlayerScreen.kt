package ru.ardcode.boostytv.feature.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.session.MediaSession
import ru.ardcode.boostytv.core.model.VideoSource
import ru.ardcode.boostytv.core.ui.component.EmptyState
import ru.ardcode.boostytv.core.ui.component.ErrorState
import ru.ardcode.boostytv.core.ui.component.LoadingState
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable
fun PlayerScreen(
    blogUrl: String,
    postId: String,
    viewModel: PlayerViewModel = hiltViewModel(),
) {
    LaunchedEffect(blogUrl, postId) { viewModel.load(blogUrl, postId) }

    val state by viewModel.state.collectAsStateWithLifecycle()

    when (val current = state) {
        is PlayerUiState.Loading -> LoadingState()

        is PlayerUiState.Locked -> EmptyState(
            title = current.title,
            detail = "Это видео доступно на другом уровне подписки. Изменить подписку можно на boosty.to.",
        )

        is PlayerUiState.Unplayable -> EmptyState(
            title = current.title,
            detail = current.reason,
        )

        is PlayerUiState.Failed -> ErrorState(
            detail = current.message,
            onRetry = { viewModel.load(blogUrl, postId) },
        )

        is PlayerUiState.Ready -> VideoSurface(
            state = current,
            onProgress = { position, duration -> viewModel.onProgress(current, position, duration) },
            onEnded = { viewModel.onPlaybackEnded(current) },
        )
    }
}

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun VideoSurface(
    state: PlayerUiState.Ready,
    onProgress: (Long, Long) -> Unit,
    onEnded: () -> Unit,
    mediaSourceFactory: (VideoSource) -> MediaSource = { buildMediaSource(it) },
) {
    val context = LocalContext.current

    val player = remember(state.postId, state.videoId, state.candidates, state.startPositionMs) {
        ExoPlayer.Builder(context)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(30_000)
            .build()
    }

    // Index into state.candidates. On a fatal error the controller steps to the
    // next candidate -- a different rendition, or the same one on the failover
    // host -- because ExoPlayer's own retry only ever re-tries the same URL.
    val fallback = remember(player) { FallbackController(player, state.candidates, mediaSourceFactory) }
    val quality = remember(player) { VideoQualityController(player, fallback, state.candidates) }
    var keepScreenOn by remember(player) { mutableStateOf(false) }
    var playbackError by remember(player) { mutableStateOf<String?>(null) }
    var playbackEnded by remember(player) { mutableStateOf(false) }
    // Keep callbacks bound to this player's video, including its final checkpoint
    // when a new Ready state replaces it during the same composition.
    val progressForPlayer = remember(player) { onProgress }
    val endedForPlayer = remember(player) { onEnded }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                keepScreenOn = player.playWhenReady && (player.playbackState == Player.STATE_READY ||
                    player.playbackState == Player.STATE_BUFFERING)
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!fallback.advance(error)) {
                    playbackError = error.localizedMessage ?: "Не удалось воспроизвести видео."
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                playbackEnded = playbackState == Player.STATE_ENDED
                if (playbackEnded) endedForPlayer()
            }

            override fun onTracksChanged(tracks: Tracks) = quality.onTracksChanged()
        }
        player.addListener(listener)
        fallback.start(startPositionMs = state.startPositionMs)

        onDispose {
            quality.dismiss()
            progressForPlayer(player.currentPosition, player.duration.coerceAtLeast(0))
            player.removeListener(listener)
            player.release()
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(player, lifecycleOwner) {
        var resumeOnStart = player.playWhenReady
        var session: MediaSession? = null
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    session?.release()
                    session = null
                    resumeOnStart = player.playWhenReady
                    player.pause()
                    progressForPlayer(player.currentPosition, player.duration.coerceAtLeast(0))
                }
                Lifecycle.Event.ON_START -> {
                    session = MediaSession.Builder(context, player).build()
                    if (resumeOnStart) player.play()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            session?.release()
        }
    }

    // Periodic checkpoint so a hard power-off still leaves a usable resume
    // point. TV users pull the plug; they do not press Back.
    LaunchedEffect(player) {
        while (isActive) {
            delay(10_000)
            if (player.isPlaying) {
                progressForPlayer(player.currentPosition, player.duration.coerceAtLeast(0))
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (playbackError == null) AndroidView(
            factory = { ctx ->
                val view = TvPlayerView(ctx)
                view.apply {
                    this.player = player
                    useController = true
                    controllerShowTimeoutMs = 4_000
                    setShowRewindButton(true)
                    setShowFastForwardButton(true)
                    setShowNextButton(false)
                    setShowPreviousButton(false)
                    quality.attach(view)
                    applyPlayerAppearance(view, state.title)
                    setBackgroundColor(android.graphics.Color.BLACK)
                    // The surface must take D-pad focus or the transport
                    // controls are unreachable with a remote.
                    isFocusable = true
                    requestFocus()
                }
            },
            onRelease = { it.player = null },
            update = {
                it.keepScreenOn = keepScreenOn
                it.player = player
                it.controllerShowTimeoutMs = if (playbackEnded) 0 else 4_000
                if (playbackEnded) it.showController()
            },
            modifier = Modifier.fillMaxSize(),
        ) else playbackError?.let { detail ->
            ErrorState(
                title = "Не удалось воспроизвести",
                detail = detail,
                onRetry = {
                    playbackError = null
                    fallback.start(player.currentPosition.coerceAtLeast(0))
                },
            )
        }
    }
}

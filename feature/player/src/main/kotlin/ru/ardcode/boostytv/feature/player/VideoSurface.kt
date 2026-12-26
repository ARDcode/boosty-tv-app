package ru.ardcode.boostytv.feature.player

import android.view.ViewGroup
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.session.MediaSession
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import ru.ardcode.boostytv.core.model.VideoSource
import ru.ardcode.boostytv.core.ui.component.EmptyState
import ru.ardcode.boostytv.core.ui.component.ErrorState
import java.util.UUID

/** Owns the player for one video: sources, checkpoints, lifecycle and the picture. */
@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun VideoSurface(
    state: PlayerUiState.Ready,
    onProgress: (Long, Long) -> Unit,
    onEnded: () -> Unit,
    onRetry: () -> Unit = {},
    mediaSourceFactory: (VideoSource) -> MediaSource = { buildMediaSource(it) },
) {
    val context = LocalContext.current
    val player = remember(state.postId, state.videoId, state.candidates, state.startPositionMs) {
        createBoostyPlayer(context)
    }

    // On a fatal error the controller steps to the next candidate -- a
    // different rendition, or the same one on the failover host -- because
    // ExoPlayer's own retry only ever re-tries the same URL.
    val fallback = remember(player) { FallbackController(player, state.candidates, state.isLive, mediaSourceFactory) }
    val quality = remember(player) { VideoQuality(player, fallback, state.candidates) }
    val playback = remember(player) { PlaybackState(player, state.isLive) }
    var failed by remember(player) { mutableStateOf(false) }
    // Keep callbacks bound to this player's video, including its final checkpoint
    // when a new Ready state replaces it during the same composition.
    val progressForPlayer = remember(player) { onProgress }
    val endedForPlayer = remember(player) { onEnded }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = playback.update()

            override fun onPlayerError(error: PlaybackException) {
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    // Paused for longer than the broadcast is kept: return to it.
                    player.seekToDefaultPosition()
                    player.prepare()
                } else if (!fallback.advance(error)) {
                    failed = true
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) endedForPlayer()
            }

            override fun onTracksChanged(tracks: Tracks) = quality.onTracksChanged()
        }
        player.addListener(listener)
        fallback.start(startPositionMs = state.startPositionMs)

        onDispose {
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
                    session?.release()
                    // Session ids must be unique in the process, and the previous
                    // video's one may still be closing.
                    session = MediaSession.Builder(context, player).setId(UUID.randomUUID().toString()).build()
                    if (state.isLive) player.seekToDefaultPosition()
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
            if (player.isPlaying) progressForPlayer(player.currentPosition, player.duration.coerceAtLeast(0))
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (failed) {
            ErrorState(
                title = if (state.isLive) "Не удалось подключиться к эфиру" else "Не удалось воспроизвести",
                detail = if (state.isLive) "Возможно, он только что закончился. Попробуйте ещё раз."
                    else "Видео не открылось ни в одном качестве. Попробуйте ещё раз — ссылки обновятся.",
                onRetry = onRetry,
            )
        } else if (state.isLive && playback.hasEnded) {
            EmptyState(title = "Эфир закончился", detail = "Запись может появиться на странице автора позже.")
        } else {
            AndroidView(
                factory = { viewContext ->
                    PlayerView(viewContext).apply {
                        useController = false
                        // Remote keys belong to the Compose controls above the picture.
                        isFocusable = false
                        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                        artworkDisplayMode = PlayerView.ARTWORK_DISPLAY_MODE_OFF
                        setBackgroundColor(android.graphics.Color.BLACK)
                        setShutterBackgroundColor(android.graphics.Color.BLACK)
                        // Keep the last frame while a new quality is opening.
                        setKeepContentOnPlayerReset(true)
                    }
                },
                update = {
                    it.player = player
                    it.keepScreenOn = playback.keepsScreenOn
                },
                onRelease = { it.player = null },
                modifier = Modifier.fillMaxSize().testTag("video"),
            )
            PlayerControls(player, playback, quality, state.title, state.author)
        }
    }
}

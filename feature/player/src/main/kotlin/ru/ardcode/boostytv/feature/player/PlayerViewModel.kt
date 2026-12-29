package ru.ardcode.boostytv.feature.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import ru.ardcode.boostytv.core.domain.repository.BlogRepository
import ru.ardcode.boostytv.core.domain.repository.LiveRepository
import ru.ardcode.boostytv.core.domain.repository.PlaybackProgressRepository
import ru.ardcode.boostytv.core.domain.repository.WatchedVideo
import ru.ardcode.boostytv.core.domain.userMessage
import ru.ardcode.boostytv.core.model.ContentBlock
import ru.ardcode.boostytv.core.model.LiveStream
import ru.ardcode.boostytv.core.model.VideoSource
import ru.ardcode.boostytv.core.ui.component.displayTitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface PlayerUiState {
    data object Loading : PlayerUiState

    data class Ready(
        val postId: String,
        val videoId: String,
        val title: String,
        val video: ContentBlock.Video,
        val candidates: List<VideoSource>,
        val startPositionMs: Long,
        val author: String = "",
        val isLive: Boolean = false,
    ) : PlayerUiState

    /** Subscription tier does not cover this post. */
    data class Locked(val title: String, val isLive: Boolean = false) : PlayerUiState

    data class Unplayable(val title: String, val reason: String) : PlayerUiState

    data class Failed(val message: String) : PlayerUiState
}

@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val blogRepository: BlogRepository,
    private val progressRepository: PlaybackProgressRepository,
    private val liveRepository: LiveRepository,
) : ViewModel() {

    private val _state = MutableStateFlow<PlayerUiState>(PlayerUiState.Loading)
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private var loadJob: Job? = null

    fun load(blogUrl: String, postId: String) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.value = PlayerUiState.Loading
            _state.value = try {
                (if (postId == LiveStream.POST_ID) resolveLive(blogUrl) else resolve(blogUrl, postId)).also { currentCoroutineContext().ensureActive() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PlayerUiState.Failed(e.userMessage())
            }
        }
    }

    private suspend fun resolveLive(blogUrl: String): PlayerUiState {
        val stream = liveRepository.stream(blogUrl)?.takeIf { it.isOnline }
            ?: return PlayerUiState.Unplayable("Эфир закончился", "Запись может появиться на странице автора позже.")
        val title = stream.title.ifBlank { "Прямой эфир" }
        if (!stream.hasAccess) return PlayerUiState.Locked(title, isLive = true)
        if (stream.sources.isEmpty()) {
            return PlayerUiState.Unplayable(title, "Boosty не прислал ссылку на этот эфир. Попробуйте открыть его позже.")
        }
        // Only a caption: the broadcast is playable without it.
        val author = try {
            blogRepository.blog(blogUrl).ownerName
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ""
        }
        return PlayerUiState.Ready(
            postId = LiveStream.POST_ID,
            // Blank on purpose: a broadcast has no position to come back to.
            videoId = "",
            title = title,
            video = ContentBlock.Video("", null, title, 0, null, null, stream.thumbnailUrl, null, null, stream.sources, true),
            candidates = stream.sources,
            startPositionMs = 0,
            author = author,
            isLive = true,
        )
    }

    private suspend fun resolve(blogUrl: String, postId: String): PlayerUiState {
        // Always re-fetch the post rather than passing it in through navigation.
        // Media URLs are short-lived and a post object cached on the home screen
        // minutes ago may already carry dead links.
        val post = blogRepository.post(blogUrl, postId)

        if (!post.hasAccess) return PlayerUiState.Locked(post.displayTitle)
        if (post.isWaitingVideo) {
            return PlayerUiState.Unplayable(post.displayTitle, "Автор уже загрузил видео. Оно появится здесь, когда Boosty закончит обработку.")
        }

        val video = post.primaryVideo
            ?: return PlayerUiState.Unplayable(post.displayTitle, "В этой публикации пока нет доступного видео.")

        val candidates = playbackCandidates(video)
        if (candidates.isEmpty()) {
            return PlayerUiState.Unplayable(post.displayTitle, "Не удалось получить ссылку на видео. Попробуйте открыть его позже.")
        }

        val resolvedVideoId = video.id.ifBlank { video.vid.orEmpty() }

        progressRepository.remember(WatchedVideo(
            postId = postId, videoId = resolvedVideoId, blogUrl = post.blogUrl.ifBlank { blogUrl },
            title = post.displayTitle, blogTitle = post.blogTitle, previewUrl = post.thumbnailUrl,
            positionMs = 0, durationMs = video.duration * 1000L, watchedAt = 0,
            publishedAt = post.publishedAt,
        ), siteSeconds = video.timeCode ?: 0)
        // Prefer what this device remembers, a finished video included; it has
        // just been dropped if the video was watched on the site since.
        val localResume = progressRepository.resumePositionMs(postId, resolvedVideoId)
        val here = progressRepository.history.first().viewed[postId]
        val startMs = when {
            localResume > 0 -> localResume
            here != null && here.progress == null -> 0
            else -> boostyResumeMs(video)
        }
        currentCoroutineContext().ensureActive()

        return PlayerUiState.Ready(
            postId = postId,
            videoId = resolvedVideoId,
            title = post.displayTitle,
            video = video,
            candidates = candidates,
            startPositionMs = startMs,
            author = post.blogTitle,
        )
    }

    fun onProgress(playback: PlayerUiState.Ready, positionMs: Long, durationMs: Long) {
        if (playback.postId.isBlank() || playback.videoId.isBlank()) return
        viewModelScope.launch {
            progressRepository.save(playback.postId, playback.videoId, positionMs, durationMs)
        }
    }

    fun onPlaybackEnded(playback: PlayerUiState.Ready) {
        if (playback.postId.isBlank() || playback.videoId.isBlank()) return
        viewModelScope.launch { progressRepository.finish(playback.postId, playback.videoId) }
    }
}

/** Boosty keeps a finished video's position at its end; that one starts over. */
internal fun boostyResumeMs(video: ContentBlock.Video): Long {
    val seconds = video.timeCode ?: return 0
    if (seconds <= 0 || video.isFinished) return 0
    return seconds * 1000L
}

package ru.ardcode.boostytv.core.domain.repository

import kotlinx.coroutines.flow.Flow
import ru.ardcode.boostytv.core.model.ViewedHere

/** An unfinished video, with enough detail to draw its card without a request. */
data class WatchedVideo(
    val postId: String,
    val videoId: String,
    val blogUrl: String,
    val title: String,
    val blogTitle: String,
    val previewUrl: String?,
    val positionMs: Long,
    val durationMs: Long,
    /** Unix epoch milliseconds of the last checkpoint. */
    val watchedAt: Long,
    /** Unix epoch seconds, as in the post; 0 when unknown. */
    val publishedAt: Long = 0,
) {
    /** 0..1, or 0 when the duration is unknown. */
    val fraction: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

/** Everything watched on this device. */
data class WatchHistory(
    /** Most recent first. */
    val unfinished: List<WatchedVideo> = emptyList(),
    /** Every video started or finished, by the id of its post. */
    val viewed: Map<String, ViewedHere> = emptyMap(),
)

interface PlaybackProgressRepository {
    val history: Flow<WatchHistory>

    /**
     * Call when a video is opened, before asking where to resume. Stores what
     * the card needs; it is unfinished once a position is saved.
     * If [siteSeconds], Boosty's own position, has moved since the last time,
     * the video was watched there later, and the position kept here is dropped.
     */
    suspend fun remember(video: WatchedVideo, siteSeconds: Int)
    /** A position close to the end finishes the video. */
    suspend fun save(postId: String, videoId: String, positionMs: Long, durationMs: Long)
    suspend fun resumePositionMs(postId: String, videoId: String): Long
    suspend fun finish(postId: String, videoId: String)

    /** Forgets every video, so the next account does not see them. */
    suspend fun clearAll()
}

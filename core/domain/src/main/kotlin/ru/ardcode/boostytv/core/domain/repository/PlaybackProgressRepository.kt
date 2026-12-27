package ru.ardcode.boostytv.core.domain.repository

import kotlinx.coroutines.flow.Flow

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

interface PlaybackProgressRepository {
    /** Unfinished videos opened on this device, most recent first. */
    val unfinished: Flow<List<WatchedVideo>>

    /** Stores what the card needs. It appears in [unfinished] once a position is saved. */
    suspend fun remember(video: WatchedVideo)
    suspend fun save(postId: String, videoId: String, positionMs: Long, durationMs: Long)
    suspend fun resumePositionMs(postId: String, videoId: String): Long
    suspend fun clear(postId: String, videoId: String)

    /** Forgets every video, so the next account does not see them. */
    suspend fun clearAll()
}

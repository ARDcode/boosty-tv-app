package ru.ardcode.boostytv.core.data.repository

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ru.ardcode.boostytv.core.domain.repository.PlaybackProgressRepository
import ru.ardcode.boostytv.core.domain.repository.WatchedVideo
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Resume points, keyed by post + video.
 *
 * Plain SharedPreferences: this is non-sensitive, must survive a cold start,
 * and is written often enough during playback that a heavier store would be
 * counterproductive. Positions keep the file and format of earlier versions;
 * the details behind "continue watching" live next to them.
 */
@Singleton
class SharedPreferencesPlaybackProgressRepository internal constructor(
    private val positions: SharedPreferences,
    private val details: SharedPreferences,
    private val now: () -> Long,
) : PlaybackProgressRepository {

    @Inject
    constructor(@ApplicationContext context: Context) : this(
        positions = context.getSharedPreferences("playback_progress", Context.MODE_PRIVATE),
        details = context.getSharedPreferences("playback_history", Context.MODE_PRIVATE),
        now = System::currentTimeMillis,
    )

    private val io = Dispatchers.IO
    private val mutex = Mutex()
    private val loaded = MutableStateFlow<List<WatchedVideo>?>(null)

    override val unfinished: Flow<List<WatchedVideo>> = loaded
        .onStart { if (loaded.value == null) change { } }
        .filterNotNull()

    override suspend fun remember(video: WatchedVideo) = change {
        details.edit().putString(key(video.postId, video.videoId), video.copy(watchedAt = now()).encode()).apply()
    }

    override suspend fun save(postId: String, videoId: String, positionMs: Long, durationMs: Long) = change {
        val key = key(postId, videoId)
        // Near the start there is nothing to resume, and near the end the
        // user has effectively finished -- storing either just produces an
        // annoying "resume" prompt.
        val meaningful = positionMs > MIN_RESUME_MS &&
            (durationMs <= 0 || positionMs < durationMs - END_MARGIN_MS)
        if (meaningful) {
            positions.edit().putLong(key, positionMs).apply()
            details.getString(key, null)?.let(::decodeWatchedVideo)?.let {
                val duration = if (durationMs > 0) durationMs else it.durationMs
                details.edit().putString(key, it.copy(durationMs = duration, watchedAt = now()).encode()).apply()
            }
        } else {
            positions.edit().remove(key).apply()
        }
    }

    override suspend fun resumePositionMs(postId: String, videoId: String): Long = withContext(io) {
        positions.getLong(key(postId, videoId), 0L)
    }

    override suspend fun clear(postId: String, videoId: String) = change {
        positions.edit().remove(key(postId, videoId)).apply()
        details.edit().remove(key(postId, videoId)).apply()
    }

    override suspend fun clearAll() = change {
        positions.edit().clear().apply()
        details.edit().clear().apply()
    }

    private suspend fun change(edit: () -> Unit) = withContext(io) {
        mutex.withLock {
            edit()
            loaded.value = read()
        }
    }

    private fun read(): List<WatchedVideo> {
        val all = details.all.mapNotNull { (key, value) ->
            (value as? String)?.let(::decodeWatchedVideo)?.let { key to it }
        }.sortedByDescending { it.second.watchedAt }
        if (all.size > MAX_ENTRIES) details.edit().apply {
            all.drop(MAX_ENTRIES).forEach { remove(it.first) }
        }.apply()
        return all.take(MAX_ENTRIES).mapNotNull { (key, video) ->
            positions.getLong(key, 0L).takeIf { it > 0 }?.let { video.copy(positionMs = it) }
        }
    }

    private fun key(postId: String, videoId: String) = "$postId:$videoId"

    private companion object {
        const val MIN_RESUME_MS = 10_000L
        const val END_MARGIN_MS = 30_000L
        const val MAX_ENTRIES = 40
    }
}

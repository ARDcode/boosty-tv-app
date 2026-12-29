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
import ru.ardcode.boostytv.core.domain.repository.WatchHistory
import ru.ardcode.boostytv.core.domain.repository.WatchedVideo
import ru.ardcode.boostytv.core.model.ViewedHere
import ru.ardcode.boostytv.core.model.isFinished
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Resume points, keyed by post + video.
 *
 * Plain SharedPreferences: this is non-sensitive, must survive a cold start,
 * and is written often enough during playback that a heavier store would be
 * counterproductive. Positions keep the file and format of earlier versions;
 * the details behind "continue watching" and the finished videos live next to them.
 */
@Singleton
class SharedPreferencesPlaybackProgressRepository internal constructor(
    private val positions: SharedPreferences,
    private val details: SharedPreferences,
    /** The time each video was finished. */
    private val finishes: SharedPreferences,
    /** Boosty's own position, in seconds, when each video was last opened here. */
    private val site: SharedPreferences,
    private val now: () -> Long,
) : PlaybackProgressRepository {

    @Inject
    constructor(@ApplicationContext context: Context) : this(
        positions = context.getSharedPreferences("playback_progress", Context.MODE_PRIVATE),
        details = context.getSharedPreferences("playback_history", Context.MODE_PRIVATE),
        finishes = context.getSharedPreferences("playback_finished", Context.MODE_PRIVATE),
        site = context.getSharedPreferences("playback_site", Context.MODE_PRIVATE),
        now = System::currentTimeMillis,
    )

    private val io = Dispatchers.IO
    private val mutex = Mutex()

    private val loaded = MutableStateFlow<WatchHistory?>(null)

    override val history: Flow<WatchHistory> = loaded
        .onStart { if (loaded.value == null) change { } }
        .filterNotNull()

    override suspend fun remember(video: WatchedVideo, siteSeconds: Int) = change {
        val key = key(video.postId, video.videoId)
        val known = siteSeconds(key)
        if (ViewedHere(null, known, at = 0).isOutdated(siteSeconds, loadedAt = now())) {
            positions.edit().remove(key).apply()
            finishes.edit().remove(key).apply()
        }
        // Zero is "unknown": it must not make the same old position look new later.
        if (siteSeconds > 0 || known == null) site.edit().putLong(key, siteSeconds.toLong()).apply()
        details.edit().putString(key, video.copy(watchedAt = now()).encode()).apply()
    }

    override suspend fun save(postId: String, videoId: String, positionMs: Long, durationMs: Long) = change {
        val key = key(postId, videoId)
        // Near the start there is nothing to resume, and near the end the
        // user has effectively finished -- storing either just produces an
        // annoying "resume" prompt.
        when {
            isFinished(positionMs, durationMs) -> markFinished(key)
            positionMs > MIN_RESUME_MS -> {
                positions.edit().putLong(key, positionMs).apply()
                details.getString(key, null)?.let(::decodeWatchedVideo)?.let {
                    val duration = if (durationMs > 0) durationMs else it.durationMs
                    details.edit().putString(key, it.copy(durationMs = duration, watchedAt = now()).encode()).apply()
                }
            }
            else -> positions.edit().remove(key).apply()
        }
    }

    override suspend fun resumePositionMs(postId: String, videoId: String): Long = withContext(io) {
        positions.getLong(key(postId, videoId), 0L)
    }

    override suspend fun finish(postId: String, videoId: String) = change { markFinished(key(postId, videoId)) }

    override suspend fun clearAll() = change {
        positions.edit().clear().apply()
        details.edit().clear().apply()
        finishes.edit().clear().apply()
        site.edit().clear().apply()
    }

    /** The details stay: the same screen can play the video again from the start. */
    private fun markFinished(key: String) {
        positions.edit().remove(key).apply()
        finishes.edit().putLong(key, now()).apply()
    }

    private suspend fun change(edit: () -> Unit) = withContext(io) {
        mutex.withLock {
            edit()
            loaded.value = read()
        }
    }

    private fun read(): WatchHistory {
        val unfinished = readUnfinished()
        val viewed = HashMap<String, ViewedHere>()
        readFinished().forEach { (key, at) ->
            viewed[key.substringBefore(':')] = ViewedHere(null, siteSeconds(key), at)
        }
        // A finished video being watched again is an unfinished one.
        unfinished.asReversed().forEach {
            viewed[it.postId] = ViewedHere(it.fraction, siteSeconds(key(it.postId, it.videoId)), it.watchedAt)
        }
        return WatchHistory(unfinished, viewed)
    }

    private fun siteSeconds(key: String): Int? = site.getLong(key, -1).takeIf { it >= 0 }?.toInt()

    private fun readFinished(): Map<String, Long> {
        val all = finishes.all
        val extra = all.size - MAX_FINISHED
        if (extra > 0) finishes.edit().apply {
            all.entries.sortedBy { it.value as? Long ?: 0L }.take(extra).forEach { remove(it.key) }
        }.apply()
        return all.mapValues { it.value as? Long ?: 0L }
    }

    private fun readUnfinished(): List<WatchedVideo> {
        val (started, idle) = details.all.mapNotNull { (key, value) ->
            (value as? String)?.let(::decodeWatchedVideo)?.let { key to it.copy(positionMs = positions.getLong(key, 0L)) }
        }.sortedByDescending { it.second.watchedAt }.partition { it.second.positionMs > 0 }
        // Counted apart: finished videos must not push out the ones to continue.
        val extra = started.drop(MAX_ENTRIES) + idle.drop(MAX_IDLE)
        if (extra.isNotEmpty()) details.edit().apply { extra.forEach { remove(it.first) } }.apply()
        return started.take(MAX_ENTRIES).map { it.second }
    }

    private fun key(postId: String, videoId: String) = "$postId:$videoId"

    private companion object {
        const val MIN_RESUME_MS = 10_000L
        const val MAX_ENTRIES = 40
        /** Just opened or finished: the player on screen may still need its own. */
        const val MAX_IDLE = 5
        const val MAX_FINISHED = 3000
    }
}

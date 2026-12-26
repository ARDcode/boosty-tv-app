package ru.ardcode.boostytv.feature.player

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import java.util.Locale

/** Player values the controls draw. Position is polled only while it is visible. */
@Stable
internal class PlaybackState(private val player: Player, val isLive: Boolean = false) {
    var isPlaying by mutableStateOf(false)
        private set
    /** What the viewer asked for: true while buffering towards playback too. */
    var wantsToPlay by mutableStateOf(true)
        private set
    var isBuffering by mutableStateOf(true)
        private set
    var hasEnded by mutableStateOf(false)
        private set
    var speed by mutableFloatStateOf(1f)
        private set
    var tracks by mutableStateOf(Tracks.EMPTY)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var bufferedMs by mutableLongStateOf(0L)
        private set

    /** Broadcasts only: how far playback is behind the live edge. */
    var behindLiveMs by mutableLongStateOf(0L)
        private set
    private val window = Timeline.Window()

    /** Right end of the timeline: the end of a recording, or "now" of a broadcast. */
    val endMs: Long get() = if (isLive) positionMs + behindLiveMs else durationMs

    /** Segments arrive in steps of several seconds, so a small distance is still "live". */
    val isAtLiveEdge: Boolean get() = behindLiveMs < 15_000

    /** Always for a recording; for a broadcast only when the server keeps enough of it. */
    var canSeek by mutableStateOf(!isLive)
        private set

    val keepsScreenOn: Boolean get() = wantsToPlay && !hasEnded

    fun update() {
        isPlaying = player.isPlaying
        wantsToPlay = player.playWhenReady
        isBuffering = player.playbackState == Player.STATE_BUFFERING
        hasEnded = player.playbackState == Player.STATE_ENDED
        speed = player.playbackParameters.speed
        tracks = player.currentTracks
        updatePosition()
    }

    fun updatePosition() {
        positionMs = player.currentPosition.coerceAtLeast(0)
        bufferedMs = player.bufferedPosition.coerceAtLeast(0)
        // Unknown while a source is being replaced; keep the last real value.
        if (player.duration > 0) durationMs = player.duration
        if (isLive && !player.currentTimeline.isEmpty) {
            player.currentTimeline.getWindow(player.currentMediaItemIndex, window)
            // After a long pause the raw position is negative: playback goes on from
            // the buffer while the server has already dropped that part.
            behindLiveMs = (window.defaultPositionMs - player.currentPosition).coerceAtLeast(0)
            canSeek = window.isSeekable && window.defaultPositionMs >= MIN_REWIND_MS
        }
    }
}

/** A shorter window is only the player's own buffer; rewinding in it would lead nowhere. */
private const val MIN_REWIND_MS = 90_000L

internal val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

internal fun speedLabel(speed: Float): String =
    if (speed == 1f) "Обычная" else speed.toString().removeSuffix(".0").replace('.', ',') + "×"

/** Groups the viewer can choose between: one per dubbing or subtitle language. */
internal fun Tracks.choices(type: @C.TrackType Int): List<Tracks.Group> =
    groups.filter { it.type == type && it.isSupported }

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun Tracks.Group.label(index: Int): String {
    val format = getTrackFormat(0)
    val language = format.language?.takeIf { it != C.LANGUAGE_UNDETERMINED }?.let {
        Locale.forLanguageTag(it).getDisplayLanguage(Locale.forLanguageTag("ru"))
            .replaceFirstChar { char -> char.titlecase(Locale.forLanguageTag("ru")) }
    }
    return listOfNotNull(language, format.label).distinct().joinToString(" · ").ifBlank { "Дорожка ${index + 1}" }
}

/** Null turns the type off, which only makes sense for subtitles. */
internal fun Player.chooseTrack(type: @C.TrackType Int, group: Tracks.Group?) {
    trackSelectionParameters = trackSelectionParameters.buildUpon()
        .clearOverridesOfType(type)
        .setTrackTypeDisabled(type, group == null)
        .apply {
            if (group != null) addOverride(TrackSelectionOverride(group.mediaTrackGroup, (0 until group.length).toList()))
        }
        .build()
}

/** 0:07, 12:34, 1:05:48. */
internal fun formatClock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val hours = total / 3600
    val minutes = total % 3600 / 60
    val seconds = total % 60
    return if (hours > 0) "%d:%02d:%02d".format(Locale.ROOT, hours, minutes, seconds)
    else "%d:%02d".format(Locale.ROOT, minutes, seconds)
}

/** A held key covers a long video quickly, a single press stays precise. */
internal fun seekStepMs(repeatCount: Int): Long = when {
    repeatCount < 6 -> 10_000L
    repeatCount < 20 -> 30_000L
    else -> 60_000L
}

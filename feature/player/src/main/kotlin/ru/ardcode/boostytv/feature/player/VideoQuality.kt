package ru.ardcode.boostytv.feature.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import ru.ardcode.boostytv.core.model.VideoSource

internal val VideoSource.resolution: Int?
    get() = when (rawType) {
        "tiny" -> 144
        "lowest" -> 240
        "low" -> 360
        "medium" -> 480
        "high" -> 720
        "full_hd" -> 1080
        "quad_hd" -> 1440
        "ultra_hd" -> 2160
        else -> null
    }

/** Include each resolution once, even when it has several codecs or CDN hosts. */
internal fun qualityResolutions(sources: List<VideoSource>, trackHeights: List<Int>): List<Int> =
    (sources.filter { it.kind == VideoSource.Kind.Progressive }.mapNotNull { it.resolution } + trackHeights)
        .filter { it > 0 }
        .distinct()
        .sortedDescending()

/** One exact rendition and its CDN alternates; never silently change a manual quality. */
internal fun sourcesForResolution(sources: List<VideoSource>, height: Int): List<VideoSource> =
    sources.filter { it.kind == VideoSource.Kind.Progressive && it.resolution == height }
        .distinctBy { it.url }

/** A manual quality is exact; "Авто" gives the choice back to the player. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class VideoQuality(
    private val player: ExoPlayer,
    private val fallback: FallbackController,
    private val candidates: List<VideoSource>,
) {
    /** Null means automatic. */
    var selected: Int? by mutableStateOf(null)
        private set

    /** Best first. Read when the panel opens: tracks are known only by then. */
    fun available(): List<Int> = qualityResolutions(
        candidates, supportedTracks().map { (group, index) -> group.getTrackFormat(index).height })

    fun select(height: Int?) {
        if (height == selected) return
        selected = height
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            .build()
        if (height == null) {
            fallback.selectSources(candidates)
            return
        }
        val progressive = sourcesForResolution(candidates, height)
        if (progressive.isNotEmpty()) {
            fallback.selectSources(progressive, keepCurrent = true)
        } else {
            // A manifest-only video: select the actual supported track.
            val adaptive = candidates.filter {
                it.kind == VideoSource.Kind.Dash || it.kind == VideoSource.Kind.Hls
            }
            if (adaptive.isNotEmpty()) fallback.selectSources(adaptive, keepCurrent = true)
            onTracksChanged()
        }
    }

    fun onTracksChanged() {
        val height = selected ?: return
        val match = supportedTracks()
            .filter { (group, index) -> group.getTrackFormat(index).height == height }
            .maxByOrNull { (group, index) -> group.getTrackFormat(index).bitrate }
            ?: return
        val override = TrackSelectionOverride(match.first.mediaTrackGroup, match.second)
        if (player.trackSelectionParameters.overrides[override.mediaTrackGroup] != override) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setOverrideForType(override)
                .build()
        }
    }

    private fun supportedTracks(): List<Pair<Tracks.Group, Int>> = buildList {
        player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.forEach { group ->
            for (index in 0 until group.length) {
                if (group.isTrackSupported(index) && group.getTrackFormat(index).height > 0) add(group to index)
            }
        }
    }
}

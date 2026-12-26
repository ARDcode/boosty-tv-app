package ru.ardcode.boostytv.feature.player

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters

internal const val SEEK_BACK_MS = 10_000L
internal const val SEEK_FORWARD_MS = 30_000L

/** Tuned for TV boxes: small heaps, slow storage, and one video at a time. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun createBoostyPlayer(context: Context): ExoPlayer {
    val heap = Runtime.getRuntime().maxMemory()
    val loadControl = DefaultLoadControl.Builder()
        // Start after one second of video instead of two and a half.
        .setBufferDurationsMs(30_000, 50_000, 1_000, 2_500)
        // A 4K stream would otherwise buffer more than some boxes give the app.
        .setTargetBufferBytes((heap / 4).coerceIn(24L shl 20, 96L shl 20).toInt())
        .setPrioritizeTimeOverSizeThresholds(false)
        .setBackBuffer(SEEK_BACK_MS.toInt(), true)
        .build()
    return ExoPlayer.Builder(context)
        // Cheap decoders advertise formats they cannot start; try the next one.
        .setRenderersFactory(DefaultRenderersFactory(context).setEnableDecoderFallback(true))
        .setLoadControl(loadControl)
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            /* handleAudioFocus = */ true,
        )
        .setHandleAudioBecomingNoisy(true)
        .setSeekParameters(SeekParameters.CLOSEST_SYNC)
        .setSeekBackIncrementMs(SEEK_BACK_MS)
        .setSeekForwardIncrementMs(SEEK_FORWARD_MS)
        .build()
}

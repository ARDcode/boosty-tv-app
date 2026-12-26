package ru.ardcode.boostytv.core.network.mapper

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import ru.ardcode.boostytv.core.model.LiveStream
import ru.ardcode.boostytv.core.network.dto.LiveStreamDto

/**
 * Same order as on Apple TV. HLS goes before DASH here, unlike for recorded
 * video: DASH works out the live edge from the clock, and a TV box's clock is
 * often wrong.
 */
private val LIVE_ORDER = listOf(
    "hls_live", "live_hls", "hls",
    "dash_live", "live_dash", "dash",
    "live_playback_hls", "live_playback_dash", "live_ondemand_hls",
)

fun LiveStreamDto.toDomain(blogUrl: String): LiveStream {
    val blocks = data + teaser
    val images = (teaser + data).filter { it.type == "image" }.map { it.url }
    val previews = blocks.map { it.preview ?: it.defaultPreview }
    return LiveStream(
        blogUrl = blogUrl,
        title = title.trim(),
        isOnline = isOnline,
        hasAccess = hasAccess,
        startedAt = startTime.asLongOrNull()?.takeIf { it > 0 },
        viewers = count?.viewers.asLongOrNull()?.toInt(),
        thumbnailUrl = (images + previews).firstOrNull { !it.isNullOrBlank() },
        // The block type is not relied on: only what its links are.
        sources = if (!isOnline || !hasAccess) emptyList() else data
            .flatMap { it.playerUrls }
            .filter { url -> LIVE_ORDER.any { it == url.type.lowercase() } }
            .sortedBy { LIVE_ORDER.indexOf(it.type.lowercase()) }
            .mapNotNull { it.toVideoSourceOrNull() }
            .distinctBy { it.url },
    )
}

private fun JsonElement?.asLongOrNull(): Long? =
    (this as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.toLong()

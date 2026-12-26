package ru.ardcode.boostytv.core.network.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** `GET /v1/blog/<blog>/video_stream`. Numbers whose type is not certain stay raw. */
@Serializable
data class LiveStreamDto(
    val title: String = "",
    val isOnline: Boolean = false,
    val hasAccess: Boolean = false,
    val startTime: JsonElement? = null,
    val count: LiveCountDto? = null,
    val data: List<ContentBlockDto> = emptyList(),
    val teaser: List<ContentBlockDto> = emptyList(),
)

@Serializable
data class LiveCountDto(val viewers: JsonElement? = null)

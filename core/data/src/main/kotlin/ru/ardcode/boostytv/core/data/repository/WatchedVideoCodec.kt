package ru.ardcode.boostytv.core.data.repository

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import ru.ardcode.boostytv.core.domain.repository.WatchedVideo

internal fun WatchedVideo.encode(): String = buildJsonObject {
    put("postId", postId)
    put("videoId", videoId)
    put("blogUrl", blogUrl)
    put("title", title)
    put("blogTitle", blogTitle)
    put("previewUrl", previewUrl)
    put("durationMs", durationMs)
    put("watchedAt", watchedAt)
    put("publishedAt", publishedAt)
}.toString()

/** Null for anything unreadable: a damaged entry only loses its own card. */
internal fun decodeWatchedVideo(raw: String): WatchedVideo? = runCatching {
    val json = Json.parseToJsonElement(raw) as JsonObject
    fun text(name: String) = json[name]?.jsonPrimitive?.contentOrNull
    fun number(name: String) = json[name]?.jsonPrimitive?.longOrNull ?: 0L
    WatchedVideo(
        postId = requireNotNull(text("postId")),
        videoId = requireNotNull(text("videoId")),
        blogUrl = requireNotNull(text("blogUrl")),
        title = text("title").orEmpty(),
        blogTitle = text("blogTitle").orEmpty(),
        previewUrl = text("previewUrl"),
        positionMs = 0,
        durationMs = number("durationMs"),
        watchedAt = number("watchedAt"),
        publishedAt = number("publishedAt"),
    )
}.getOrNull()

package ru.ardcode.boostytv.core.domain.repository

import ru.ardcode.boostytv.core.model.LiveStream

interface LiveRepository {
    /** The author's broadcast, on air or announced; null when there is none. */
    suspend fun stream(blogUrl: String): LiveStream?
}

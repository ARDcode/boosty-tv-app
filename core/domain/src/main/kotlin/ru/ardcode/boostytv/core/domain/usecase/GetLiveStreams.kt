package ru.ardcode.boostytv.core.domain.usecase

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import ru.ardcode.boostytv.core.domain.repository.LiveRepository
import ru.ardcode.boostytv.core.model.LiveStream

/**
 * Which of the authors are on air now, most watched first.
 *
 * Boosty has no list of broadcasts, so every author is asked in turn. A failed
 * request counts as "not on air": this only decorates the page.
 */
class GetLiveStreams(private val live: LiveRepository) {
    suspend operator fun invoke(blogUrls: List<String>): List<LiveStream> = coroutineScope {
        val requests = Semaphore(PARALLEL_REQUESTS)
        blogUrls.distinct().take(MAX_AUTHORS).map { url ->
            async {
                requests.withPermit {
                    try {
                        live.stream(url)?.takeIf { it.isOnline }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }
            }
        }.awaitAll().filterNotNull().sortedByDescending { it.viewers ?: 0 }
    }

    private companion object {
        const val PARALLEL_REQUESTS = 6
        const val MAX_AUTHORS = 60
    }
}

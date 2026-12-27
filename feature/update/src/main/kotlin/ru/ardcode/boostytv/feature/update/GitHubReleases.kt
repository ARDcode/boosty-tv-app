package ru.ardcode.boostytv.feature.update

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** The downloaded file is not the one GitHub described. */
internal class DamagedUpdateException : IOException("Checksum or size does not match the release")

/**
 * Published releases of the app.
 *
 * It has an HTTP client of its own on purpose: the app's usual ones add the
 * viewer's Boosty session and headers, which are none of GitHub's business.
 */
class GitHubReleases internal constructor(
    private val releasesUrl: HttpUrl,
    private val client: OkHttpClient,
) {
    constructor() : this(
        "https://api.github.com/repos/ARDcode/boosty-tv-app/releases?per_page=20".toHttpUrl(),
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build(),
    )

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    /** Null when [installed] is the newest version there is. */
    suspend fun newerThan(installed: String): AppUpdate? = withContext(Dispatchers.IO) {
        val body = request(releasesUrl.toString()) { response ->
            if (!response.isSuccessful) throw IOException("GitHub answered ${response.code}")
            response.body?.string().orEmpty()
        }
        json.decodeFromString<List<ReleaseDto>>(body)
            .filter { !it.draft && !it.prerelease }
            .mapNotNull { release -> release.apk()?.let { Triple(it.version(), it, release) } }
            .filter { (version) -> compareVersions(version, installed) > 0 }
            .sortedWith { a, b -> compareVersions(b.first, a.first) }
            .takeIf { it.isNotEmpty() }
            ?.let { newer ->
                val (version, asset) = newer.first()
                AppUpdate(
                    version = version,
                    apkUrl = asset.browser_download_url,
                    sizeBytes = asset.size,
                    sha256 = asset.digest?.removePrefix("sha256:")?.lowercase()?.takeIf { it.length == 64 },
                    changes = newer.map { (number, _, release) -> VersionChanges(number, parseNotes(release.body.orEmpty())) }
                        .filter { it.lines.isNotEmpty() },
                )
            }
    }

    /** Leaves a complete, verified file at [target] or throws and leaves nothing. */
    suspend fun download(update: AppUpdate, target: File, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        target.parentFile?.mkdirs()
        val partial = File(target.path + ".part")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var received = 0L
            request(update.apkUrl) { response ->
                if (!response.isSuccessful) throw IOException("GitHub answered ${response.code}")
                val source = response.body?.byteStream() ?: throw IOException("Empty answer")
                partial.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var shown = -1
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = source.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        received += count
                        val percent = if (update.sizeBytes > 0) (received * 100 / update.sizeBytes).toInt() else 0
                        if (percent != shown) {
                            shown = percent
                            onProgress((percent / 100f).coerceIn(0f, 1f))
                        }
                    }
                }
            }
            val sum = digest.digest().joinToString("") { "%02x".format(it) }
            if (received != update.sizeBytes || (update.sha256 != null && sum != update.sha256)) throw DamagedUpdateException()
            target.delete()
            if (!partial.renameTo(target)) throw IOException("Could not store the update")
        } finally {
            partial.delete()
        }
    }

    /** Reads block their thread, so cancelling the coroutine also has to break the connection. */
    private suspend fun <T> request(url: String, read: suspend (Response) -> T): T = coroutineScope {
        val call = client.newCall(Request.Builder().url(url)
            // GitHub refuses requests without a User-Agent.
            .header("User-Agent", "BoostyTV").build())
        val guard = launch(start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { call.cancel() }
        }
        try {
            call.execute().use { read(it) }
        } catch (e: IOException) {
            // A connection broken by cancelling is not a network problem.
            ensureActive()
            throw e
        } finally {
            guard.cancel()
        }
    }

    @Serializable
    @Suppress("PropertyName", "ConstructorParameterNaming")
    private data class AssetDto(
        val name: String = "",
        val size: Long = 0,
        val digest: String? = null,
        val browser_download_url: String = "",
    ) {
        fun version() = APK_NAME.matchEntire(name)?.groupValues?.get(1).orEmpty()
    }

    @Serializable
    private data class ReleaseDto(
        val draft: Boolean = false,
        val prerelease: Boolean = false,
        val body: String? = null,
        val assets: List<AssetDto> = emptyList(),
    ) {
        fun apk() = assets.firstOrNull { it.version().isNotEmpty() && it.browser_download_url.isNotEmpty() }
    }

    private companion object {
        /** The name the build workflow gives the file; the only place with the exact version. */
        val APK_NAME = Regex("""boosty-tv-v(\d+(?:\.\d+)*)\.apk""")
    }
}

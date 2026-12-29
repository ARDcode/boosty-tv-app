package ru.ardcode.boostytv.core.auth.pairing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.ardcode.boostytv.core.domain.auth.BoostySocialOAuth
import ru.ardcode.boostytv.core.domain.auth.SocialProvider
import ru.ardcode.boostytv.core.domain.auth.pairing.BrowserSignIn
import java.net.InetAddress
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Waits on this phone for the browser that Boosty's page sends back with the
 * one-time code. Listens on the loopback address only: nobody on the network
 * can reach it.
 */
internal class BrowserReturnServer(private val appPackage: String) : BrowserSignIn {
    private var server: MiniHttpServer? = null

    override suspend fun start(
        provider: SocialProvider,
        onResult: (BrowserSignIn.Result) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        stop()
        val attempt = Attempt(provider, onResult)
        val started = MiniHttpServer(0, InetAddress.getByName(LOOPBACK), attempt::answer)
        val port = started.start()
        attempt.state = BoostySocialOAuth.appState(
            provider = provider,
            deviceId = UUID.randomUUID().toString(),
            port = port,
            nonce = UUID.randomUUID().toString(),
        )
        synchronized(this@BrowserReturnServer) { server = started }
        BoostySocialOAuth.authorizeUrlWithState(provider, attempt.state)
    }

    @Synchronized
    override fun stop() {
        server?.stop()
        server = null
    }

    private inner class Attempt(
        private val provider: SocialProvider,
        private val onResult: (BrowserSignIn.Result) -> Unit,
    ) {
        @Volatile var state = ""
        private val finished = AtomicBoolean(false)

        fun answer(request: HttpRequest): HttpResponse {
            if (request.method != "GET" || request.path != RETURN_PATH) return HttpResponse.notFound()
            val result = when (val parsed = BoostySocialOAuth.parseAppReturn(request.query, state, provider)) {
                is BoostySocialOAuth.Parsed.Code -> BrowserSignIn.Result.Code(parsed.value)
                is BoostySocialOAuth.Parsed.ProviderError ->
                    if (parsed.error == "access_denied") BrowserSignIn.Result.Cancelled
                    else BrowserSignIn.Result.Failed(parsed.error.take(60))
                BoostySocialOAuth.Parsed.NotRecognised -> return HttpResponse.badRequest()
            }
            // A page reloaded by hand gets the same answer, but counts once.
            if (finished.compareAndSet(false, true)) onResult(result)
            return HttpResponse.html(page(result is BrowserSignIn.Result.Code))
        }
    }

    /** Seen only when the browser is a separate app: a browser tab over the app closes by itself. */
    private fun page(received: Boolean): String = """
        <!DOCTYPE html><html lang="ru"><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <meta name="color-scheme" content="dark"><title>Boosty TV</title></head>
        <body style="margin:0;padding:48px 24px;background:#0E0F12;color:#F2F3F5;text-align:center;
                     font:16px/1.6 -apple-system,BlinkMacSystemFont,Roboto,sans-serif">
          <main style="max-width:480px;margin:8vh auto">
            <h1 style="font-size:26px;line-height:1.25">${if (received) "Вход получен" else "Вход не выполнен"}</h1>
            <p style="color:#B8BDC7">Вернитесь в приложение Boosty TV.</p>
            <a style="display:block;margin-top:28px;padding:15px;border-radius:12px;background:#F5A623;
                      color:#1A1206;font-weight:700;text-decoration:none"
               href="intent://return#Intent;scheme=boostytv;package=$appPackage;end">Открыть Boosty TV</a>
          </main>
        </body></html>
    """.trimIndent()

    private companion object {
        const val LOOPBACK = "127.0.0.1"

        /** The path of Boosty's own redirect page, which it keeps when it sends the browser on. */
        const val RETURN_PATH = "/app/oauth_redirect"
    }
}

package ru.ardcode.boostytv.feature.pairing

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Message
import android.view.KeyEvent
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import ru.ardcode.boostytv.core.ui.component.LoadingState
import ru.ardcode.boostytv.core.ui.component.ScreenBackdrop
import ru.ardcode.boostytv.core.ui.component.ScreenHeading
import ru.ardcode.boostytv.core.ui.component.TvActionButton
import ru.ardcode.boostytv.core.ui.theme.Overscan
import kotlin.coroutines.resume

private const val BOOSTY_URL = "https://boosty.to/"

/**
 * Desktop Chrome user-agent. Google refuses to sign in inside anything that
 * identifies as an Android WebView; presenting as desktop Chrome usually gets
 * past that check. It is a workaround Google can tighten at any time, which is
 * why the screen also recognises Google's refusal page and offers QR instead.
 */
private const val DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

/**
 * Sign-in on the TV itself through Boosty's own login page, for accounts that
 * use Google, YouTube or Twitch and cannot use phone sign-in.
 *
 * Boosty runs social sign-in in a popup window and completes it with a
 * postMessage handshake between the popup and the page that opened it. A
 * WebView without multi-window support returns null from window.open, so the
 * handshake can never happen -- the popup here is a real second WebView handed
 * back through WebViewTransport, which keeps the two windows connected.
 */
@Composable
fun WebLoginScreen(
    onSignedIn: () -> Unit,
    onBack: () -> Unit,
    onUseQr: () -> Unit,
    viewModel: WebLoginViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(state) {
        if (state == WebLoginUiState.Success) onSignedIn()
    }

    when (val current = state) {
        WebLoginUiState.Browsing -> BrowsingContent(viewModel, onExit = onBack)

        WebLoginUiState.Saving, WebLoginUiState.Success -> LoadingState()

        WebLoginUiState.GoogleRefused -> MessagePanel(
            title = "Google не разрешил вход на ТВ",
            detail = "Google иногда блокирует вход во встроенном браузере. " +
                "Войдите через QR-код — вход пройдёт в браузере на вашем телефоне или компьютере.",
            primaryText = "Войти через QR-код",
            onPrimary = onUseQr,
            secondaryText = "Попробовать снова",
            onSecondary = viewModel::retry,
            onBack = onBack,
        )

        is WebLoginUiState.Failed -> MessagePanel(
            title = "Вход не завершён",
            detail = current.message,
            primaryText = "Попробовать снова",
            onPrimary = viewModel::retry,
            secondaryText = "Войти через QR-код",
            onSecondary = onUseQr,
            onBack = onBack,
        )
    }
}

@Composable
private fun BrowsingContent(viewModel: WebLoginViewModel, onExit: () -> Unit) {
    val context = LocalContext.current
    val host = remember {
        WebLoginHost(
            context = context,
            onExit = onExit,
            onGoogleRefused = viewModel::onGoogleRefused,
            onLoadFailed = viewModel::onPageLoadFailed,
        )
    }
    DisposableEffect(host) { onDispose { host.destroy() } }

    // Sample Boosty's storage once a second. Polling rather than hooking a
    // redirect: Boosty is a single-page app, so finishing sign-in does not
    // necessarily produce a navigation the WebView can observe.
    LaunchedEffect(host) {
        while (isActive) {
            viewModel.onStorageSampled(host.main.evaluate(WebLoginProbe.READ_SESSION_JS))
            delay(1_000)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Text(
            "Выберите Google, YouTube или Twitch и войдите как обычно. " +
                "Текст удобнее вводить с телефона: приложение Google TV → «Пульт» → клавиатура. " +
                "«Назад» — выйти.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth()
                .padding(horizontal = Overscan.Horizontal, vertical = 12.dp),
        )
        AndroidView(
            factory = { host.container },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/**
 * Owns the main WebView and at most one popup on top of it.
 *
 * Back is handled on the WebViews themselves: while one has focus it receives
 * the key before the activity does, so the popup can close, then the page can
 * go back, and only then does the screen exit.
 */
private class WebLoginHost(
    context: Context,
    private val onExit: () -> Unit,
    private val onGoogleRefused: () -> Unit,
    private val onLoadFailed: () -> Unit,
) {
    val container = FrameLayout(context)
    val main: WebView = createWebView(context, isPopup = false)
    private var popup: WebView? = null
    private var loginDialogAttempts = 0
    private var loginDialogOpened = false

    init {
        container.addView(main, matchParent())
        main.loadUrl(BOOSTY_URL)
        main.requestFocus()
    }

    fun destroy() {
        closePopup()
        main.stopLoading()
        container.removeAllViews()
        main.destroy()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(context: Context, isPopup: Boolean): WebView = WebView(context).apply {
        settings.javaScriptEnabled = true
        // Without DOM storage localStorage silently no-ops, and the session can
        // never be read back -- which looks exactly like a login that did not take.
        settings.domStorageEnabled = true
        settings.userAgentString = DESKTOP_UA
        settings.setSupportMultipleWindows(true)
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        settings.builtInZoomControls = false

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

        isFocusable = true
        isFocusableInTouchMode = true

        setOnKeyListener { _, keyCode, event ->
            if (keyCode != KeyEvent.KEYCODE_BACK) return@setOnKeyListener false
            if (event.action == KeyEvent.ACTION_UP) handleBack()
            true
        }

        webViewClient = object : WebViewClient() {
            // Everything stays inside this browser. Handing Google's pages to an
            // external browser would put the resulting session where the app
            // can never read it.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = false

            override fun onPageFinished(view: WebView, url: String?) {
                val host = url?.let { Uri.parse(it).host }.orEmpty()
                if (host.endsWith("google.com")) {
                    checkGoogleRefusal(view)
                    // Google renders its pages client-side; look again once settled.
                    view.postDelayed({ checkGoogleRefusal(view) }, 1_500)
                } else if (!isPopup && host.endsWith("boosty.to")) {
                    openLoginDialogSoon()
                }
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                // A failed font or tracker must not abort sign-in; only the
                // main document of the main window matters.
                if (!isPopup && request.isForMainFrame) onLoadFailed()
            }
        }

        webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message,
            ): Boolean {
                if (isPopup) return false // No nested popups.
                closePopup()
                val child = createWebView(view.context, isPopup = true)
                container.addView(child, matchParent())
                popup = child
                child.requestFocus()
                (resultMsg.obj as WebView.WebViewTransport).webView = child
                resultMsg.sendToTarget()
                return true
            }

            override fun onCloseWindow(window: WebView) {
                if (window === popup) closePopup()
            }
        }
    }

    private fun handleBack() {
        val open = popup
        when {
            open != null && open.canGoBack() -> open.goBack()
            open != null -> closePopup()
            main.canGoBack() -> main.goBack()
            else -> onExit()
        }
    }

    private fun closePopup() {
        val open = popup ?: return
        popup = null
        container.removeView(open)
        open.stopLoading()
        open.destroy()
        main.requestFocus()
    }

    /** Clicks Boosty's own "Войти" so the user starts on the provider buttons. */
    private fun openLoginDialogSoon() {
        if (loginDialogOpened || loginDialogAttempts >= MAX_DIALOG_ATTEMPTS) return
        main.postDelayed({
            if (loginDialogOpened) return@postDelayed
            loginDialogAttempts++
            main.evaluateJavascript(WebLoginProbe.OPEN_LOGIN_DIALOG_JS) { result ->
                val outcome = result?.trim('"')
                if (outcome == "clicked" || outcome == "signed-in") {
                    loginDialogOpened = true
                } else {
                    openLoginDialogSoon() // The SPA may not have rendered its header yet.
                }
            }
        }, DIALOG_RETRY_MILLIS)
    }

    private fun checkGoogleRefusal(view: WebView) {
        view.evaluateJavascript(WebLoginProbe.READ_PAGE_JS) { raw ->
            val (pageHost, text) = WebLoginProbe.splitPair(raw)
            if (WebLoginProbe.isGoogleRefusal(pageHost, text)) onGoogleRefused()
        }
    }

    private fun matchParent() = FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT,
    )

    private companion object {
        const val MAX_DIALOG_ATTEMPTS = 8
        const val DIALOG_RETRY_MILLIS = 700L
    }
}

/** Bridges WebView's callback-style evaluation into a coroutine. */
private suspend fun WebView.evaluate(script: String): String? =
    suspendCancellableCoroutine { continuation ->
        evaluateJavascript(script) { result -> if (continuation.isActive) continuation.resume(result) }
    }

@Composable
private fun MessagePanel(
    title: String,
    detail: String,
    primaryText: String,
    onPrimary: () -> Unit,
    secondaryText: String,
    onSecondary: () -> Unit,
    onBack: () -> Unit,
) {
    val firstButton = remember { FocusRequester() }
    LaunchedEffect(Unit) { firstButton.requestFocus() }

    ScreenBackdrop {
        Box(
            modifier = Modifier.fillMaxSize()
                .padding(horizontal = Overscan.Horizontal, vertical = Overscan.Vertical),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 720.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                ScreenHeading(title, detail)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    TvActionButton(primaryText, onPrimary,
                        modifier = Modifier.focusRequester(firstButton), primary = true)
                    TvActionButton(secondaryText, onSecondary)
                    TvActionButton("Назад", onBack)
                }
            }
        }
    }
}

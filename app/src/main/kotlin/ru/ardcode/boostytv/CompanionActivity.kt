package ru.ardcode.boostytv

import android.app.UiModeManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.browser.customtabs.CustomTabsIntent
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import ru.ardcode.boostytv.core.ui.theme.BoostyTvTheme
import ru.ardcode.boostytv.feature.pairing.companion.CompanionEvent
import ru.ardcode.boostytv.feature.pairing.companion.CompanionSignInScreen
import ru.ardcode.boostytv.feature.pairing.companion.CompanionSignInViewModel

/**
 * What the app opens with on a phone: a helper that signs the TV in.
 *
 * The browser opens as a tab in this activity's own task. That is what lets
 * the app close it: Android allows an app to come forward by itself only when
 * it already has a screen in the task the user is looking at.
 */
@AndroidEntryPoint
class CompanionActivity : ComponentActivity() {
    private val viewModel: CompanionSignInViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isTelevision()) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }
        val dark = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = dark, navigationBarStyle = dark)
        if (savedInstanceState == null) follow(intent)
        // Not tied to the screen being visible: the code arrives while the
        // browser covers it.
        lifecycleScope.launch { viewModel.events.collect(::handle) }
        setContent {
            BoostyTvTheme {
                CompanionSignInScreen(viewModel, onClose = ::finish)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        follow(intent)
    }

    /** `boostytv://tv?host=192.168.1.5&port=8765`, the button on the page behind the QR code. */
    private fun follow(intent: Intent) {
        val link = intent.data?.takeIf { it.scheme == "boostytv" && it.host == "tv" } ?: return
        val host = link.getQueryParameter("host") ?: return
        val port = link.getQueryParameter("port")?.toIntOrNull() ?: return
        viewModel.openTv(host, port)
    }

    private fun handle(event: CompanionEvent) = when (event) {
        is CompanionEvent.OpenBrowser -> openInBrowser(event.url)
        CompanionEvent.ReturnToApp -> startActivity(
            Intent(this, CompanionActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }

    private fun openInBrowser(url: String) {
        try {
            CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(this, Uri.parse(url))
        } catch (_: ActivityNotFoundException) {
            viewModel.browserMissing()
        }
    }

    /** Boxes disagree on how they present themselves, so any one sign is enough. */
    private fun isTelevision(): Boolean {
        val mode = getSystemService(Context.UI_MODE_SERVICE) as UiModeManager
        return mode.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            !packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN) ||
            !hasBattery()
    }

    /** Some boxes claim to be a touch phone in everything else. */
    private fun hasBattery(): Boolean =
        registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true) ?: true
}

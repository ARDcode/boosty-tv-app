package ru.ardcode.boostytv

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.Window
import androidx.annotation.RequiresApi
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import ru.ardcode.boostytv.core.ui.Motion

/**
 * Turns animations off on a TV that cannot draw them.
 *
 * No list of models tells how fast a TV is, so its frames are measured while
 * the app is used. The verdict is kept for a week or until an update: with
 * animations off there is nothing left to measure, and Android makes an app
 * faster over time.
 */
internal class FrameWatch(private val activity: Activity) {
    private val store = activity.getSharedPreferences("motion", Context.MODE_PRIVATE)
    private val version = PackageInfoCompat.getLongVersionCode(activity.packageManager.getPackageInfo(activity.packageName, 0))
    private var release: () -> Unit = {}

    fun start() {
        val isLowRam = (activity.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).isLowRamDevice
        val age = System.currentTimeMillis() - store.getLong(SLOW_SINCE, 0)
        val wasSlow = age in 0 until VERDICT_MS && store.getLong(SLOW_VERSION, 0) == version
        Motion.isReduced = isLowRam || wasSlow
        if (!Motion.isReduced && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) release = measure()
    }

    fun stop() {
        release()
        release = {}
    }

    @RequiresApi(Build.VERSION_CODES.N)
    private fun measure(): () -> Unit {
        val thread = HandlerThread("frames", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
        val pace = FramePace()
        val startedAt = SystemClock.elapsedRealtime()
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            // Everything is slow while the app starts and the page loads.
            val isStarting = SystemClock.elapsedRealtime() - startedAt < STARTUP_MS
            if (!isStarting && pace.isTooSlow(metrics.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000)) {
                store.edit {
                    putLong(SLOW_SINCE, System.currentTimeMillis())
                    putLong(SLOW_VERSION, version)
                }
                activity.runOnUiThread {
                    Motion.isReduced = true
                    stop()
                }
            }
        }
        activity.window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper))
        return {
            activity.window.removeOnFrameMetricsAvailableListener(listener)
            thread.quitSafely()
        }
    }

    private companion object {
        const val SLOW_SINCE = "slow_since"
        const val SLOW_VERSION = "slow_version"
        const val STARTUP_MS = 15_000L
        const val VERDICT_MS = 7 * 24 * 60 * 60_000L
    }
}

/** Looks at the last [WINDOW] frames, so that a single long one decides nothing. */
internal class FramePace {
    private val slow = BooleanArray(WINDOW)
    private var seen = 0

    fun isTooSlow(frameMs: Long): Boolean {
        slow[seen++ % WINDOW] = frameMs > SLOW_FRAME_MS
        return seen >= WINDOW && slow.count { it } >= SLOW_FRAMES
    }

    companion object {
        const val WINDOW = 60
        const val SLOW_FRAMES = 30
        /** Three missed frames in a row: fewer than twenty a second. */
        const val SLOW_FRAME_MS = 50L
    }
}

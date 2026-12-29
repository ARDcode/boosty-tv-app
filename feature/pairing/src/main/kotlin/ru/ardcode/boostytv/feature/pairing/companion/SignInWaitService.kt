package ru.ardcode.boostytv.feature.pairing.companion

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import ru.ardcode.boostytv.feature.pairing.R
import javax.inject.Inject

/**
 * Holds the process awake while the user signs in in the browser.
 *
 * Android freezes an app soon after another one covers it. The browser would
 * then come back with the code to a phone where nobody answers -- typically
 * for people who fetch a confirmation code from yet another app.
 */
class SignInWaitService : Service() {
    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName("Вход на телевизоре").build(),
        )
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE)
        }
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.auth_tv)
            .setContentTitle("Ждём вход в браузере")
            .setContentText("Когда закончите, телевизор подключится сам.")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else 0
        runCatching { ServiceCompat.startForeground(this, NOTIFICATION, notification, type) }
            .onFailure { Log.w(TAG, "Android refused to hold the app", it) }
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed(::stopSelf, LONGEST_WAIT_MILLIS)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    /** Without the service the sign-in still works as long as Android leaves the app alone. */
    class Control @Inject constructor(@ApplicationContext private val context: Context) : SignInWait {
        private val intent get() = Intent(context, SignInWaitService::class.java)

        override fun begin() {
            // The plain call: the user has just tapped a button in the app. The
            // "foreground" one would crash the app if it were stopped at once.
            runCatching { context.startService(intent) }
                .onFailure { Log.w(TAG, "Could not hold the app while signing in", it) }
        }

        override fun end() {
            runCatching { context.stopService(intent) }
        }
    }

    private companion object {
        const val TAG = "SignInWaitService"
        const val CHANNEL = "tv_sign_in"
        const val NOTIFICATION = 1
        const val LONGEST_WAIT_MILLIS = 10 * 60 * 1000L
    }
}

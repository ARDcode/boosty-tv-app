package ru.ardcode.boostytv.feature.update

import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile
import javax.inject.Inject

enum class InstallResult { Installed, Cancelled, NotAllowed, NoSpace, Incompatible, Failed }

/**
 * Hands a downloaded update to the system installer.
 *
 * Android asks the viewer to confirm, and the first time also to allow this
 * app to install others. It accepts only an APK signed with the same key as
 * the installed app, so a substituted file cannot get through.
 */
class ApkInstaller @Inject constructor(@ApplicationContext private val context: Context) {

    /** False when the system is going to ask for the permission first. */
    val isAllowed: Boolean
        get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    /** On success the system replaces and stops the app, so usually nothing is returned. */
    suspend fun install(apk: File): InstallResult {
        val profile = withContext(Dispatchers.IO) { compileProfile(apk, Build.VERSION.SDK_INT) }
        val status = install(apk, profile)
        // The profile only makes the app faster. A system that does not accept it gets the APK alone.
        return (if (profile != null && status == PackageInstaller.STATUS_FAILURE_INVALID) install(apk, null) else status)
            .toInstallResult()
    }

    private suspend fun install(apk: File, profile: ByteArray?): Int {
        val installer = context.packageManager.packageInstaller
        // Leftovers of attempts the viewer abandoned keep their copy of the file.
        withContext(Dispatchers.IO) {
            installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        }
        val result = CompletableDeferred<Int>()
        val action = "${context.packageName}.UPDATE_STATUS"
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                        try {
                            context.startActivity(requireNotNull(confirm).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: ActivityNotFoundException) {
                            result.complete(PackageInstaller.STATUS_FAILURE_BLOCKED)
                        } catch (_: IllegalArgumentException) {
                            result.complete(PackageInstaller.STATUS_FAILURE)
                        }
                    }
                    else -> result.complete(status)
                }
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        var sessionId = -1
        try {
            withContext(Dispatchers.IO) {
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(context.packageName)
                    setSize(apk.length() + (profile?.size ?: 0))
                }
                sessionId = installer.createSession(params)
                installer.openSession(sessionId).use { session ->
                    session.openWrite("update.apk", 0, apk.length()).use { output ->
                        apk.inputStream().use { it.copyTo(output) }
                        session.fsync(output)
                    }
                    // Belongs to the APK by its name.
                    if (profile != null) session.openWrite("update.dm", 0, profile.size.toLong()).use { output ->
                        output.write(profile)
                        session.fsync(output)
                    }
                    // The installer fills in the outcome, so the intent has to stay mutable.
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                        (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                    session.commit(PendingIntent.getBroadcast(
                        context, sessionId, Intent(action).setPackage(context.packageName), flags).intentSender)
                }
            }
            return result.await()
        } catch (_: IOException) {
            return PackageInstaller.STATUS_FAILURE_STORAGE
        } catch (_: SecurityException) {
            return PackageInstaller.STATUS_FAILURE_BLOCKED
        } finally {
            context.unregisterReceiver(receiver)
            if (!result.isCompleted && sessionId >= 0) runCatching { installer.abandonSession(sessionId) }
        }
    }

    private fun Int.toInstallResult() = when (this) {
        PackageInstaller.STATUS_SUCCESS -> InstallResult.Installed
        PackageInstaller.STATUS_FAILURE_ABORTED -> InstallResult.Cancelled
        PackageInstaller.STATUS_FAILURE_BLOCKED -> InstallResult.NotAllowed
        PackageInstaller.STATUS_FAILURE_STORAGE -> InstallResult.NoSpace
        PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE,
        PackageInstaller.STATUS_FAILURE_INVALID -> InstallResult.Incompatible
        else -> InstallResult.Failed
    }
}

/**
 * The list of code that Android should compile while installing [apk], or null.
 *
 * Without it an app installed from a file runs through the interpreter, which
 * is several times slower. Android takes the list only next to the APK, and
 * each generation has a format of its own; the release build puts all of them
 * into the APK as assets/compile/api<first version>.dm.
 */
internal fun compileProfile(apk: File, sdk: Int): ByteArray? = runCatching {
    ZipFile(apk).use { zip ->
        zip.entries().asSequence()
            .mapNotNull { entry -> PROFILE_NAME.matchEntire(entry.name)?.let { it.groupValues[1].toInt() to entry } }
            .filter { (from) -> from <= sdk }
            .maxByOrNull { (from) -> from }
            ?.let { (_, entry) -> zip.getInputStream(entry).use { it.readBytes() } }
    }
}.getOrNull()

private val PROFILE_NAME = Regex("""assets/compile/api(\d{2})\.dm""")

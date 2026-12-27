package ru.ardcode.boostytv.feature.update

import android.content.Context
import android.content.pm.ApplicationInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject

/** What the update has to know about this installation. */
class InstalledApp @Inject constructor(@ApplicationContext private val context: Context) {
    private val prefs = context.getSharedPreferences("app_update", Context.MODE_PRIVATE)

    val version: String by lazy { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }

    /** A debug build has another package and key: a release would be installed next to it. */
    val canBeUpdated: Boolean get() = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0

    /** In the cache, so the system may reclaim it. */
    val updateFile: File get() = File(context.cacheDir, "updates/update.apk")

    fun isPostponed(version: String, now: Long): Boolean =
        prefs.getString(KEY_VERSION, null) == version && now < prefs.getLong(KEY_UNTIL, 0)

    fun postpone(version: String, until: Long) =
        prefs.edit().putString(KEY_VERSION, version).putLong(KEY_UNTIL, until).apply()

    private companion object {
        const val KEY_VERSION = "postponed_version"
        const val KEY_UNTIL = "postponed_until"
    }
}

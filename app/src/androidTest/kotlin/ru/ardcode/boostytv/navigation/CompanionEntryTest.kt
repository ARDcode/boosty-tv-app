package ru.ardcode.boostytv.navigation

import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until

/** One APK, two faces: a TV always gets the TV app, a phone gets the sign-in helper. */
@RunWith(AndroidJUnit4::class)
class CompanionEntryTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val isTv = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

    /** The way launchers without a TV mode and installers open an app. */
    private fun openFromOrdinaryLauncher() = context.startActivity(
        context.packageManager.getLaunchIntentForPackage(context.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK),
    )

    @Test fun eachLauncherSeesItsOwnEntry() {
        fun activity(category: String) = context.packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(category).setPackage(context.packageName), 0,
        ).single().activityInfo.name
        assertEquals("ru.ardcode.boostytv.MainActivity", activity(Intent.CATEGORY_LEANBACK_LAUNCHER))
        assertEquals("ru.ardcode.boostytv.CompanionActivity", activity(Intent.CATEGORY_LAUNCHER))
    }

    @Test fun phoneOpensTheSignInHelper() {
        assumeTrue(!isTv)
        openFromOrdinaryLauncher()
        assertNotNull(device.wait(Until.findObject(By.text("Вход на телевизоре")), 10_000))
        assertNotNull(device.findObject(By.text("Войти через Google")))
    }

    @Test fun tvNeverShowsTheSignInHelper() {
        assumeTrue(isTv)
        openFromOrdinaryLauncher()
        // Signed out here; the TV's own choice of sign-in methods.
        assertNotNull(device.wait(Until.findObject(By.text("Ваш Boosty на большом экране")), 10_000))
        assertFalse(device.hasObject(By.text("Вход на телевизоре")))
    }
}

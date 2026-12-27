package ru.ardcode.boostytv.core.auth.pairing

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Like the YouTube unblockers common on TVs: a VPN whose address exists only inside the TV. */
class TestVpnService : VpnService() {
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        tunnel = Builder().addAddress(ADDRESS, 32).addRoute("0.0.0.0", 0).setSession("test").establish()
        return START_NOT_STICKY
    }

    companion object {
        const val ADDRESS = "10.10.10.10"
        @Volatile var tunnel: ParcelFileDescriptor? = null
    }
}

class LanAddressVpnTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val service = Intent(context, TestVpnService::class.java)

    private fun shell(command: String) = InstrumentationRegistry.getInstrumentation().uiAutomation
        .executeShellCommand(command).use { ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }

    private fun vpnIsActive() = manager.getNetworkCapabilities(manager.activeNetwork)
        ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true

    private fun waitFor(what: String, check: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 10_000
        while (!check()) {
            assertTrue(what, SystemClock.elapsedRealtime() < deadline)
            SystemClock.sleep(100)
        }
    }

    @After fun tearDown() {
        TestVpnService.tunnel?.close()
        context.stopService(service)
        shell("appops set ${context.packageName} ACTIVATE_VPN default")
    }

    @Test fun aVpnDoesNotReplaceTheAddressPhonesCanReach() {
        val before = LanAddress(context).find() as LanAddress.Result.Found
        assertNotEquals(TestVpnService.ADDRESS, before.ip)

        shell("appops set ${context.packageName} ACTIVATE_VPN allow")
        VpnService.prepare(context)
        context.startService(service)
        waitFor("The VPN did not start") { TestVpnService.tunnel != null && vpnIsActive() }

        assertEquals(before.ip, (LanAddress(context).find() as LanAddress.Result.Found).ip)
    }
}

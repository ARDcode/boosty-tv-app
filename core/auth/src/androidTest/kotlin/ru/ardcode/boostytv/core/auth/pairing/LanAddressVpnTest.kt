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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

/** Like the YouTube unblockers common on TVs: a VPN whose address exists only inside the TV. */
class TestVpnService : VpnService() {
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        tunnel = Builder().addAddress(ADDRESS, 32).addRoute("0.0.0.0", 0).setSession("test")
            .apply { if (intent?.getBooleanExtra(BYPASS, false) == true) allowBypass() }.establish()
        return START_NOT_STICKY
    }

    companion object {
        const val ADDRESS = "10.10.10.10"
        const val BYPASS = "bypass"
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
        TestVpnService.tunnel = null
        context.stopService(service)
        shell("appops set ${context.packageName} ACTIVATE_VPN default")
    }

    @Test fun aVpnDoesNotReplaceTheAddressPhonesCanReach() {
        val before = LanAddress(context).find() as LanAddress.Result.Found
        assertNotEquals(TestVpnService.ADDRESS, before.ip)

        startVpn(bypass = false)

        assertEquals(before.ip, (LanAddress(context).find() as LanAddress.Result.Found).ip)
    }

    @Test fun neighboursAreReachedAroundAVpnThatAllowsIt() {
        assumeTrue("Needs an emulator", reachesGateway(::aroundVpn))
        startVpn(bypass = true)
        assertFalse("The VPN has to swallow ordinary connections", reachesGateway(::ordinary))
        assertTrue(reachesGateway(::aroundVpn))
    }

    private fun startVpn(bypass: Boolean) {
        shell("appops set ${context.packageName} ACTIVATE_VPN allow")
        VpnService.prepare(context)
        context.startService(service.putExtra(TestVpnService.BYPASS, bypass))
        waitFor("The VPN did not start") { TestVpnService.tunnel != null && vpnIsActive() }
    }

    /** Nothing listens there, but only a reached host can refuse a connection. The test VPN swallows everything. */
    private fun reachesGateway(connect: (String, Int) -> Socket): Boolean = try {
        connect("10.0.2.2", 1).close()
        true
    } catch (e: IOException) {
        e.toString().contains("ECONNREFUSED")
    }

    private fun aroundVpn(host: String, port: Int) =
        AndroidHomeNetwork.current(LanAddress(context))!!.connect(host, port, 2_000)

    private fun ordinary(host: String, port: Int) = Socket().apply { connect(InetSocketAddress(host, port), 2_000) }
}

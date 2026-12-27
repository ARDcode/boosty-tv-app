package ru.ardcode.boostytv.core.auth.pairing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.ardcode.boostytv.core.auth.pairing.LanAddress.Candidate
import ru.ardcode.boostytv.core.auth.pairing.LanAddress.Companion.chooseAddress

class LanAddressTest {
    private fun chosen(vararg candidates: Candidate) = chooseAddress(candidates.toList())?.ip

    @Test fun `tunnels and mobile data are never offered`() {
        assertEquals("192.168.1.5", chosen(Candidate("tun0", "10.10.10.10", isActive = true), Candidate("wlan0", "192.168.1.5")))
        assertNull(chosen(Candidate("tun0", "10.8.0.2"), Candidate("rmnet_data0", "10.33.1.2"), Candidate("ppp0", "10.0.0.2")))
    }

    @Test fun `the network in use wins, then one with a router`() {
        val cable = Candidate("eth0", "192.168.1.5", hasGateway = true)
        val wifi = Candidate("wlan0", "192.168.2.5", hasGateway = true)
        assertEquals("192.168.2.5", chosen(cable, wifi.copy(isActive = true)))
        assertEquals("192.168.1.5", chosen(wifi.copy(hasGateway = false), cable))
    }

    @Test fun `Wi-Fi Direct is the last resort`() {
        val direct = Candidate("p2p-p2p0-0", "192.168.49.1")
        assertEquals("192.168.1.5", chosen(direct, Candidate("wlan0", "192.168.1.5")))
        assertEquals("100.64.3.7", chosen(direct, Candidate("wlan0", "100.64.3.7", isPrivate = false)))
        assertEquals("192.168.49.1", chosen(direct))
    }
}

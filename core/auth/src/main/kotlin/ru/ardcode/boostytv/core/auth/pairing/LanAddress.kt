package ru.ardcode.boostytv.core.auth.pairing

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket

/**
 * Finds the IPv4 address another device on this network can reach.
 *
 * Returns a [Result] rather than a nullable String on purpose. The previous
 * version collapsed every possible failure into `null`, so the screen could
 * only ever say "not on a network" -- true or not -- and there was nothing to
 * debug from. Now the reason travels with the failure.
 */
class LanAddress(private val context: Context) {

    sealed interface Result {
        data class Found(val ip: String, val source: String) : Result

        /** @param detail what was actually observed, shown on screen. */
        data class NotFound(val detail: String) : Result
    }

    fun find(): Result {
        val observed = mutableListOf<String>()
        val chosen = chooseAddress(fromNetworks(observed)) ?: chooseAddress(fromInterfaces(observed))
        if (chosen != null) {
            Log.d(TAG, "Pairing will advertise ${chosen.ip} (${chosen.interfaceName}) of $observed")
            return Result.Found(chosen.ip, chosen.interfaceName)
        }
        val detail = if (observed.isEmpty()) {
            "No network interfaces reported any address."
        } else {
            "Found only: ${observed.distinct().joinToString(", ")}"
        }
        Log.w(TAG, "No usable IPv4 address. $detail")
        return Result.NotFound(detail)
    }

    /**
     * The network that owns [ip], so a connection can go through the home
     * router even while a VPN takes everything else. Null for an address that
     * Android does not list as a network, such as this phone's own hotspot.
     */
    @Suppress("DEPRECATION")
    fun networkOf(ip: String): Network? = runCatching {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        manager?.allNetworks?.firstOrNull { network ->
            manager.getLinkProperties(network)?.linkAddresses.orEmpty().any { it.address.hostAddress == ip }
        }
    }.getOrNull()

    /**
     * Every network Android is connected to, not just the active one: while a
     * VPN is on, the active network is the VPN, and its address exists only
     * inside this TV. Apps that unblock a site or filter ads are VPNs too.
     */
    @Suppress("DEPRECATION") // The replacement is a callback; one look is enough here.
    private fun fromNetworks(observed: MutableList<String>): List<Candidate> = runCatching {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return@runCatching emptyList()
        val active = manager.activeNetwork
        manager.allNetworks.flatMap { network ->
            val properties = manager.getLinkProperties(network) ?: return@flatMap emptyList()
            val capabilities = manager.getNetworkCapabilities(network)
            val name = properties.interfaceName.orEmpty()
            val isLocal = capabilities != null &&
                !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
            properties.linkAddresses.map { it.address }.onEach { observed += "$name=${it.hostAddress}" }
                .filter { isLocal && it.isUsableIpv4() }
                .map { address -> Candidate(name, address.hostAddress.orEmpty(), address.isSiteLocalAddress,
                    isActive = network == active, hasGateway = properties.routes.any { it.isDefaultRoute }) }
        }
    }.getOrElse {
        Log.d(TAG, "ConnectivityManager lookup failed; falling back to interface scan", it)
        emptyList()
    }

    private fun fromInterfaces(observed: MutableList<String>): List<Candidate> = runCatching {
        // Documented to return null on some devices.
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { iface ->
                // A plain predicate rather than filterIsInstance<Pair<_, Inet4Address>>():
                // generic arguments are erased, so that matched IPv6 as well.
                iface.inetAddresses.toList().onEach { observed += "${iface.name}=${it.hostAddress}" }
                    .filter { it.isUsableIpv4() && !iface.isPointToPoint }
                    .map { Candidate(iface.name, it.hostAddress.orEmpty(), it.isSiteLocalAddress) }
            }
    }.getOrElse {
        Log.w(TAG, "Could not enumerate network interfaces", it)
        emptyList()
    }

    private fun InetAddress.isUsableIpv4(): Boolean =
        this is Inet4Address && !isLoopbackAddress && !isLinkLocalAddress && !isAnyLocalAddress

    internal data class Candidate(
        val interfaceName: String,
        val ip: String,
        val isPrivate: Boolean = true,
        val isActive: Boolean = false,
        val hasGateway: Boolean = false,
    )

    companion object {
        private const val TAG = "LanAddress"

        /** Tunnels and mobile data: nobody on the home network can reach them. */
        private val UNREACHABLE = Regex("^(tun|tap|ppp|wg|ipsec|xfrm|rmnet|ccmni|clat|v4-|dummy).*")

        /**
         * The address a phone on the home network is most likely to reach. One
         * behind a router wins over Wi-Fi Direct, which TVs keep up for remotes
         * and screen sharing. An address outside the private ranges is still
         * accepted: some providers hand out 100.64.x to the whole home.
         */
        internal fun chooseAddress(candidates: List<Candidate>): Candidate? = candidates
            .filterNot { UNREACHABLE.matches(it.interfaceName) }
            .sortedWith(compareByDescending<Candidate> { it.isActive }
                .thenByDescending { it.hasGateway }
                .thenBy { it.interfaceName.startsWith("p2p") }
                .thenByDescending { it.isPrivate })
            .firstOrNull()

        /**
         * A free TCP port. Bind-then-release, because the QR must be rendered
         * before anyone can scan it, so the port has to be known up front.
         */
        fun freePort(): Int = ServerSocket(0).use { it.localPort }
    }
}

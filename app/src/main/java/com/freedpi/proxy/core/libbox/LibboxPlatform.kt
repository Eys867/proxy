package com.freedpi.proxy.core.libbox

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import com.freedpi.proxy.service.tunnel.TunControl
import com.freedpi.proxy.service.tunnel.TunSession
import io.nekohasekai.libbox.BridgeOptions
import io.nekohasekai.libbox.BridgeSession
import io.nekohasekai.libbox.ConnectionOwner
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.LocalDNSTransport
import io.nekohasekai.libbox.NeighborUpdateListener
import io.nekohasekai.libbox.NetworkInterface
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.PlatformUser
import io.nekohasekai.libbox.RoutePrefix
import io.nekohasekai.libbox.RoutePrefixIterator
import io.nekohasekai.libbox.ShellSession
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState

/**
 * sing-box platform glue.
 *
 * The app owns the VPN permission and the TUN device, so [openTun] maps the
 * sing-box tun options to a [android.net.VpnService.Builder] call and hands the
 * descriptor back to Go. The default-interface monitor tells sing-box which
 * physical network to dial through, because the app itself is excluded from
 * its own VPN.
 */
internal class LibboxPlatform(
    private val context: Context,
    private val tun: TunControl,
    private val onTun: (TunSession) -> Unit,
) : PlatformInterface {

    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var monitorListener: InterfaceUpdateListener? = null

    override fun openTun(options: TunOptions): Int {
        val mtu = options.mtu
        val autoRoute = options.autoRoute
        val dnsMode = options.dnsMode?.value
        val v4 = options.inet4Address.toPrefixList()
        val v6 = options.inet6Address.toPrefixList()
        val dns = options.dnsServerAddress.toStringList()

        Log.i(TAG, "openTun: mtu=$mtu autoRoute=$autoRoute v4=$v4 v6=$v6 dns=$dns")

        val session = tun.establish {
            setMtu(mtu)
            for (prefix in v4) addAddress(prefix.address(), prefix.prefix())
            for (prefix in v6) addAddress(prefix.address(), prefix.prefix())
            if (autoRoute) {
                if (dnsMode != null && dnsMode != "disabled") {
                    for (server in dns) addDnsServer(server)
                }
                if (v4.isNotEmpty()) addRoute("0.0.0.0", 0)
                if (v6.isNotEmpty()) addRoute("::", 0)
            }
        } ?: error("VPN-разрешение не выдано")
        onTun(session)
        Log.i(TAG, "openTun: fd=${session.fd}")
        return session.fd
    }

    override fun autoDetectInterfaceControl(fd: Int) {
        if (!tun.protect(fd)) Log.w(TAG, "protect(fd=$fd) refused")
    }

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        monitorListener = listener
        if (networkCallback != null) return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = publish(network)

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) =
                publish(network)

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) =
                publish(network)
        }
        networkCallback = callback
        runCatching { connectivity?.registerDefaultNetworkCallback(callback) }
            .onFailure { Log.e(TAG, "cannot watch the default network", it) }
    }

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        monitorListener = null
        networkCallback?.let { runCatching { connectivity?.unregisterNetworkCallback(it) } }
        networkCallback = null
    }

    private fun publish(network: Network) {
        val listener = monitorListener ?: return
        val manager = connectivity ?: return
        val link = manager.getLinkProperties(network) ?: return
        val name = link.interfaceName ?: return
        val caps = manager.getNetworkCapabilities(network)
        // The default callback also reports our own VPN: using tun0 as the dial
        // interface leaves sing-box with no usable network at all.
        if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return
        val index = runCatching { java.net.NetworkInterface.getByName(name)?.index }.getOrNull() ?: return
        val expensive = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)?.not() ?: false
        Log.i(TAG, "default interface: $name index=$index")
        val constrained = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_CONGESTED)?.not() ?: false
        runCatching { listener.updateDefaultInterface(name, index, expensive, constrained) }
            .onFailure { Log.e(TAG, "updateDefaultInterface($name) failed", it) }
    }

    override fun getInterfaces(): NetworkInterfaceIterator {
        val list = runCatching {
            java.net.NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().mapNotNull { nif ->
                runCatching {
                    NetworkInterface().apply {
                        name = nif.name
                        index = nif.index
                        mtu = nif.mtu
                        // sing-box parses these with MustParsePrefix: a bare
                        // address (or one with a %zone) panics the whole process.
                        addresses = StringList(
                            nif.interfaceAddresses.mapNotNull { link ->
                                val host = link.address?.hostAddress ?: return@mapNotNull null
                                "${host.substringBefore('%')}/${link.networkPrefixLength}"
                            },
                        )
                        flags = if (nif.isUp) 1 else 0
                        type = 0
                        metered = false
                    }
                }.getOrNull()
            }
        }.getOrDefault(emptyList())
        return InterfaceIterator(list.iterator())
    }

    override fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String?,
        sourcePort: Int,
        destinationAddress: String?,
        destinationPort: Int,
    ): ConnectionOwner = throw UnsupportedOperationException("connection owner is not used")

    override fun createBridge(options: BridgeOptions?): BridgeSession =
        throw UnsupportedOperationException("bridge needs root")

    override fun lookupUser(username: String?): PlatformUser =
        throw UnsupportedOperationException("user lookup is not used")

    override fun openShellSession(
        user: PlatformUser?,
        command: String?,
        args: StringIterator?,
        workingDir: String?,
        rows: Int,
        cols: Int,
    ): ShellSession = throw UnsupportedOperationException("shell needs root")

    override fun readSystemSSHHostKey(): String =
        throw UnsupportedOperationException("ssh host key is not used")

    override fun lookupSFTPServer(): String =
        throw UnsupportedOperationException("sftp is not used")

    override fun startNeighborMonitor(listener: NeighborUpdateListener?) = Unit

    override fun closeNeighborMonitor(listener: NeighborUpdateListener?) = Unit

    override fun registerMyInterface(name: String?) = Unit

    override fun sendNotification(notification: io.nekohasekai.libbox.Notification?) = Unit

    override fun cancelNotification(identifier: String?, typeID: Int) = Unit

    override fun clearDNSCache() = Unit

    override fun checkPlatformShell() = Unit

    override fun localDNSTransport(): LocalDNSTransport? = null

    override fun readWIFIState(): WIFIState? = null

    override fun tailscaleHostname(): String = ""

    override fun includeAllNetworks(): Boolean = false

    override fun underNetworkExtension(): Boolean = false

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true

    override fun usePlatformBridge(): Boolean = false

    override fun usePlatformShell(): Boolean = false

    override fun useProcFS(): Boolean = false

    private class InterfaceIterator(
        private val source: Iterator<NetworkInterface>,
    ) : NetworkInterfaceIterator {
        override fun hasNext(): Boolean = source.hasNext()
        override fun next(): NetworkInterface = source.next()
    }

    private fun StringList(values: List<String>): StringIterator = object : StringIterator {
        private val source = values.iterator()
        override fun hasNext(): Boolean = source.hasNext()
        override fun next(): String = source.next()
        override fun len(): Int = values.size
    }

    private fun RoutePrefixIterator.toPrefixList(): List<RoutePrefix> {
        val result = ArrayList<RoutePrefix>()
        while (hasNext()) result.add(next())
        return result
    }

    private fun StringIterator.toStringList(): List<String> {
        val result = ArrayList<String>()
        while (hasNext()) result.add(next())
        return result
    }

    private companion object {
        const val TAG = "LibboxPlatform"
    }
}

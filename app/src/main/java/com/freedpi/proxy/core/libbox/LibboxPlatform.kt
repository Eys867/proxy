package com.freedpi.proxy.core.libbox

import android.net.NetworkCapabilities
import android.util.Log
import com.freedpi.proxy.core.EngineConfig
import com.freedpi.proxy.core.EngineState
import com.freedpi.proxy.core.EngineType
import com.freedpi.proxy.core.TunnelEngine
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * sing-box platform glue.
 *
 * The app owns the VPN permission and the TUN device, so [openTun] maps the
 * sing-box tun options to a [android.net.VpnService.Builder] call and hands the
 * descriptor back to Go. Everything the app does not need (root shell, bridge,
 * WIFI state) is answered with a neutral value or an exception.
 */
internal class LibboxPlatform(
    private val tun: TunControl,
    private val onTun: (TunSession) -> Unit,
) : PlatformInterface {

    override fun openTun(options: TunOptions): Int {
        val mtu = options.mtu
        val autoRoute = options.autoRoute
        val dnsMode = options.dnsMode?.value
        val v4 = options.inet4Address.toPrefixList()
        val v6 = options.inet6Address.toPrefixList()
        val dns = options.dnsServerAddress.toStringList()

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
        return session.fd
    }

    override fun autoDetectInterfaceControl(fd: Int) {
        if (!tun.protect(fd)) Log.w(TAG, "protect(fd=$fd) refused")
    }

    override fun getInterfaces(): NetworkInterfaceIterator {
        val list = runCatching {
            java.net.NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().mapNotNull { nif ->
                runCatching {
                    NetworkInterface().apply {
                        name = nif.name
                        index = nif.index
                        mtu = nif.mtu
                        addresses = StringList(
                            nif.interfaceAddresses.mapNotNull { it.address?.hostAddress },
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

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener?) = Unit

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener?) = Unit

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

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = false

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

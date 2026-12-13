package com.freedpi.proxy.service.runners

import com.freedpi.proxy.service.BypassMode
import com.freedpi.proxy.service.dns.DnsRelay
import com.freedpi.proxy.service.dns.DohResolver
import com.freedpi.proxy.service.tunnel.TunControl
import com.freedpi.proxy.service.tunnel.TunSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext

/**
 * SMART_DNS: only DNS is captured and answered over DoH, everything else stays direct.
 *
 * The TUN has no default route, so no app traffic enters it except the DNS
 * packets sent to the virtual resolver address.
 */
class SmartDnsRunner(
    private val tun: TunControl,
    private val resolver: DohResolver,
    private val scope: CoroutineScope,
    private val publish: (RunnerUpdate) -> Unit,
) : TunnelRunner {

    override val mode: BypassMode = BypassMode.SMART_DNS

    private var session: TunSession? = null
    private var relay: Job? = null

    override suspend fun start(): Result<Unit> = withContext(Dispatchers.IO) {
        val newSession = tun.establish {
            addAddress(TUN_ADDRESS, 32)
            addDnsServer(TUN_ADDRESS)
            addRoute(TUN_ADDRESS, 32)
            setMtu(TUN_MTU)
        } ?: return@withContext Result.failure(IllegalStateException("VPN-разрешение не выдано"))

        session = newSession
        publish(RunnerUpdate(detail = "DoH: ${resolver.hostLabel}"))
        relay = DnsRelay(
            session = newSession,
            resolver = resolver,
            onLatency = { latencyMs -> publish(RunnerUpdate(latencyMs = latencyMs)) },
        ).start(scope)
        Result.success(Unit)
    }

    override suspend fun stop() {
        relay?.cancel()
        relay = null
        session?.close()
        session = null
    }

    private companion object {
        const val TUN_ADDRESS = "10.111.0.1"
        const val TUN_MTU = 1500
    }
}

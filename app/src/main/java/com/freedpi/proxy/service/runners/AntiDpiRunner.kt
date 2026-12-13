package com.freedpi.proxy.service.runners

import com.freedpi.proxy.service.BypassMode
import com.freedpi.proxy.service.byedpi.AntiDpiPreset
import com.freedpi.proxy.service.byedpi.ByeDpiAdapter
import com.freedpi.proxy.service.dns.DnsRelay
import com.freedpi.proxy.service.dns.DohResolver
import com.freedpi.proxy.service.tunnel.TunControl
import com.freedpi.proxy.service.tunnel.TunSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ANTI_DPI: native ByeDPI helper on 127.0.0.1:[ByeDpiAdapters.SOCKS_PORT] with a
 * TUN on top and DoH for DNS.
 *
 * With the stub adapter (no libbyedpi.so) the mode connects in stub state and
 * creates no TUN, so nothing is blackholed. With the real adapter the TUN needs
 * tun2socks; when that symbol is absent the start reports an error instead.
 */
class AntiDpiRunner(
    private val tun: TunControl,
    private val adapter: ByeDpiAdapter,
    private val resolver: DohResolver,
    private val preset: AntiDpiPreset,
    private val dohUrl: String,
    private val scope: CoroutineScope,
    private val publish: (RunnerUpdate) -> Unit,
) : TunnelRunner {

    override val mode: BypassMode = BypassMode.ANTI_DPI

    private var session: TunSession? = null
    private var relay: Job? = null
    private var watchdog: Job? = null

    override suspend fun start(): Result<Unit> = withContext(Dispatchers.IO) {
        val started = adapter.start(preset, dohUrl)
        if (started.isFailure) {
            return@withContext Result.failure(
                IllegalStateException(started.exceptionOrNull()?.message ?: "ByeDPI не запустился")
            )
        }
        publish(RunnerUpdate(detail = adapter.label))

        if (adapter.stub) {
            // No native helper, so no TUN either: traffic stays direct.
            return@withContext Result.success(Unit)
        }

        val newSession = tun.establish {
            addAddress(TUN_ADDRESS, 32)
            addDnsServer(TUN_ADDRESS)
            addRoute("0.0.0.0", 0)
            setMtu(TUN_MTU)
        }
        if (newSession == null) {
            runCatching { adapter.stop() }
            return@withContext Result.failure(IllegalStateException("VPN-разрешение не выдано"))
        }
        session = newSession

        val bridged = adapter.attachTun(newSession)
        if (bridged.isFailure) {
            runCatching { adapter.stop() }
            newSession.close()
            session = null
            return@withContext Result.failure(
                IllegalStateException(bridged.exceptionOrNull()?.message ?: "tun2socks не запустился")
            )
        }

        relay = DnsRelay(
            session = newSession,
            resolver = resolver,
            onLatency = { latencyMs -> publish(RunnerUpdate(latencyMs = latencyMs)) },
        ).start(scope)
        watchdog = scope.launch { watchProcess() }
        Result.success(Unit)
    }

    override suspend fun stop() {
        watchdog?.cancel()
        watchdog = null
        relay?.cancel()
        relay = null
        session?.close()
        session = null
        runCatching { adapter.stop() }
    }

    private suspend fun watchProcess() {
        while (currentCoroutineContext().isActive) {
            delay(WATCH_INTERVAL_MS)
            if (!adapter.isRunning()) {
                publish(RunnerUpdate(error = "Процесс ByeDPI остановился."))
                return
            }
        }
    }

    private companion object {
        const val TUN_ADDRESS = "10.111.0.1"
        const val TUN_MTU = 1500
        const val WATCH_INTERVAL_MS = 5_000L
    }
}

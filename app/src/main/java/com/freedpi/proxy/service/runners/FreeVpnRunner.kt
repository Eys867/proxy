package com.freedpi.proxy.service.runners

import android.net.VpnService
import com.freedpi.proxy.core.EngineProvider
import com.freedpi.proxy.core.EngineState
import com.freedpi.proxy.core.TunnelEngine
import com.freedpi.proxy.service.BypassMode
import com.freedpi.proxy.service.NodeConfigMapper
import com.freedpi.proxy.service.NodePicker
import com.freedpi.proxy.service.tunnel.TunControl
import com.freedpi.proxy.service.tunnel.TunSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * FREE_VPN: whole traffic through the best subscription node.
 *
 * One refresh, then connect to the best living node. A watchdog moves to the next
 * node when the engine reports an error or is no longer running. With a stub
 * engine no TUN is created, so the device never loses connectivity.
 */
class FreeVpnRunner(
    private val tun: TunControl,
    private val picker: NodePicker,
    private val scope: CoroutineScope,
    private val publish: (RunnerUpdate) -> Unit,
) : TunnelRunner {

    override val mode: BypassMode = BypassMode.FREE_VPN

    private val mutex = Mutex()
    private val used = mutableSetOf<String>()

    private var engine: TunnelEngine? = null
    private var session: TunSession? = null
    private var watchdog: Job? = null

    @Volatile
    private var stopped = false

    override suspend fun start(): Result<Unit> {
        withContext(Dispatchers.IO) { picker.refreshBadge() }
        val connected = mutex.withLock { connectOnce() }
        if (connected.isFailure) return connected
        watchdog = scope.launch { watchLoop() }
        return Result.success(Unit)
    }

    override suspend fun stop() {
        stopped = true
        watchdog?.cancel()
        watchdog = null
        withContext(Dispatchers.IO) {
            mutex.withLock { releaseNodeLocked() }
        }
    }

    // -------------------------------------------------------------- internals ---

    private suspend fun connectOnce(): Result<Unit> = withContext(Dispatchers.IO) {
        val pick = picker.best(used)
            ?: return@withContext Result.failure(IllegalStateException("Нет доступных нод. Обновите подписку."))
        used += pick.node.id

        val type = NodeConfigMapper.engineTypeFor(pick.node)
        val handle = EngineProvider.create(type)
        engine = handle.engine
        publish(
            RunnerUpdate(
                latencyMs = pick.latencyMs,
                badge = picker.lastBadge,
                detail = NodeConfigMapper.describe(handle, pick.node),
            )
        )

        val started = handle.engine.start(NodeConfigMapper.toConfig(pick.node, type))
        if (started.isFailure) {
            runCatching { handle.engine.stop() }
            engine = null
            val reason = started.exceptionOrNull()?.message ?: "ядро не запустилось"
            return@withContext Result.failure(IllegalStateException(reason))
        }

        if (!handle.stub) {
            val newSession = tun.establish { configureFullTunnel() }
            if (newSession == null) {
                runCatching { handle.engine.stop() }
                engine = null
                return@withContext Result.failure(IllegalStateException("VPN-разрешение не выдано"))
            }
            session = newSession
        }
        Result.success(Unit)
    }

    private suspend fun watchLoop() {
        var fails = 0
        while (currentCoroutineContext().isActive && !stopped) {
            val current = engine ?: return
            val change = withTimeoutOrNull(WATCH_INTERVAL_MS) {
                current.state.first { it is EngineState.Error || it is EngineState.Idle }
            }
            if (change == null && current.isRunning()) continue

            fails += 1
            if (fails > MAX_FAILOVERS) {
                publish(RunnerUpdate(error = "Соединение потеряно. Ноды не отвечают."))
                return
            }

            publish(RunnerUpdate(detail = "Переключение ноды", badge = null, latencyMs = null))
            val ok = withContext(Dispatchers.IO) {
                mutex.withLock {
                    releaseNodeLocked()
                    connectOnce().isSuccess
                }
            }
            if (!ok) {
                publish(RunnerUpdate(error = "Нет рабочих нод. Проверьте подписку."))
                return
            }
        }
    }

    private suspend fun releaseNodeLocked() {
        session?.close()
        session = null
        val current = engine
        engine = null
        runCatching { current?.stop() }
    }

    private fun VpnService.Builder.configureFullTunnel() {
        addAddress("10.111.0.2", 32)
        addRoute("0.0.0.0", 0)
        addDnsServer("1.1.1.1")
        addDnsServer("8.8.8.8")
        setMtu(1500)
    }

    private companion object {
        const val WATCH_INTERVAL_MS = 5_000L
        const val MAX_FAILOVERS = 4
    }
}

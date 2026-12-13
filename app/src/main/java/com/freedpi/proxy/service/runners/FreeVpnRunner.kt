package com.freedpi.proxy.service.runners

import android.content.Context
import com.freedpi.proxy.core.EngineProvider
import com.freedpi.proxy.core.EngineState
import com.freedpi.proxy.core.TunnelEngine
import com.freedpi.proxy.service.BypassMode
import com.freedpi.proxy.service.NodeConfigMapper
import com.freedpi.proxy.service.NodePicker
import com.freedpi.proxy.service.tunnel.TunControl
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
 * One refresh, then connect to the best living node. a watchdog moves to the
 * next node when the engine reports an error or is no longer running. The
 * engine owns the TUN (sing-box or Xray), so the runner never builds one.
 */
class FreeVpnRunner(
    private val context: Context,
    private val tun: TunControl,
    private val picker: NodePicker,
    private val scope: CoroutineScope,
    private val publish: (RunnerUpdate) -> Unit,
) : TunnelRunner {

    override val mode: BypassMode = BypassMode.FREE_VPN

    private val mutex = Mutex()
    private val used = mutableSetOf<String>()

    private var engine: TunnelEngine? = null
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
        val handle = EngineProvider.create(type, context, tun)
        engine = handle.engine
        publish(
            RunnerUpdate(
                latencyMs = pick.latencyMs,
                badge = picker.lastBadge,
                detail = NodeConfigMapper.describe(handle, pick.node),
            )
        )

        val config = runCatching { NodeConfigMapper.toConfig(pick.node, type) }
        if (config.isFailure) {
            releaseNodeLocked()
            return@withContext Result.failure(
                IllegalStateException(config.exceptionOrNull()?.message ?: "Плохая нода"),
            )
        }

        val started = handle.engine.start(config.getOrThrow())
        if (started.isFailure) {
            val reason = started.exceptionOrNull()?.message ?: "ядро не запустилось"
            releaseNodeLocked()
            return@withContext Result.failure(IllegalStateException(reason))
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
        val current = engine
        engine = null
        runCatching { current?.stop() }
    }

    private companion object {
        const val WATCH_INTERVAL_MS = 5_000L
        const val MAX_FAILOVERS = 4
    }
}

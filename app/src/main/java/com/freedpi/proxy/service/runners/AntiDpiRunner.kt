package com.freedpi.proxy.service.runners

import android.content.Context
import com.freedpi.proxy.core.EngineConfig
import com.freedpi.proxy.core.EngineType
import com.freedpi.proxy.core.libbox.LibboxTunnelEngine
import com.freedpi.proxy.core.libbox.SingBoxConfig
import com.freedpi.proxy.service.BypassMode
import com.freedpi.proxy.service.byedpi.AntiDpiPreset
import com.freedpi.proxy.service.byedpi.ByeDpiAdapter
import com.freedpi.proxy.service.byedpi.ByeDpiAdapters
import com.freedpi.proxy.service.tunnel.TunControl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ANTI_DPI: native ByeDPI helper (ciadpi) on 127.0.0.1:[ByeDpiAdapters.PORT].
 *
 * ciadpi is a socks5 proxy, so sing-box moves the packets between the TUN and
 * that port and resolves DNS over DoH. With the stub adapter (no libbyedpi.so)
 * no TUN is created and traffic stays direct.
 */
class AntiDpiRunner(
    private val context: Context,
    private val tun: TunControl,
    private val adapter: ByeDpiAdapter,
    private val preset: AntiDpiPreset,
    private val dohUrl: String,
    private val scope: CoroutineScope,
    private val publish: (RunnerUpdate) -> Unit,
) : TunnelRunner {

    override val mode: BypassMode = BypassMode.ANTI_DPI

    private var front: LibboxTunnelEngine? = null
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

        val engine = LibboxTunnelEngine(context.filesDir, tun)
        val config = EngineConfig(
            type = EngineType.LIBBOX,
            rawConfig = SingBoxConfig.front(ByeDpiAdapters.PORT).toString(),
        )
        val frontStarted = engine.start(config)
        if (frontStarted.isFailure) {
            runCatching { adapter.stop() }
            return@withContext Result.failure(
                IllegalStateException(frontStarted.exceptionOrNull()?.message ?: "sing-box не запустился")
            )
        }
        front = engine
        watchdog = scope.launch { watchProcess() }
        Result.success(Unit)
    }

    override suspend fun stop() {
        watchdog?.cancel()
        watchdog = null
        front?.stop()
        front = null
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
        const val WATCH_INTERVAL_MS = 5_000L
    }
}

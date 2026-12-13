package com.freedpi.proxy.core.xray

import android.content.Context
import android.util.Log
import com.freedpi.proxy.core.EngineConfig
import com.freedpi.proxy.core.EngineState
import com.freedpi.proxy.core.EngineType
import com.freedpi.proxy.core.TunnelEngine
import com.freedpi.proxy.service.tunnel.TunControl
import com.freedpi.proxy.service.tunnel.TunSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import go.Seq
import java.io.File
import java.util.UUID

/**
 * FREE_VPN through Xray (libv2ray.aar).
 *
 * The app creates the TUN, passes its descriptor to `startLoop` and Xray moves
 * the packets itself. Used for vless / vmess / trojan nodes.
 */
class XrayTunnelEngine(
    private val context: Context,
    private val tun: TunControl,
) : TunnelEngine {

    override val type: EngineType = EngineType.LIBV2RAY

    private val _state = MutableStateFlow<EngineState>(EngineState.Idle)
    override val state: StateFlow<EngineState> = _state.asStateFlow()

    private var controller: CoreController? = null
    private var session: TunSession? = null

    override fun isRunning(): Boolean = controller?.isRunning == true

    override suspend fun start(config: EngineConfig): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val json = config.rawConfig?.takeIf { it.isNotBlank() }
                ?: error("Пустой конфиг Xray")
            ensureCoreEnv(context)

            val newSession = tun.establish {
                addAddress(TUN_ADDRESS, 32)
                addRoute("0.0.0.0", 0)
                addDnsServer("1.1.1.1")
                addDnsServer("8.8.8.8")
                setMtu(TUN_MTU)
            } ?: error("VPN-разрешение не выдано")
            session = newSession

            val newController = Libv2ray.newCoreController(
                object : CoreCallbackHandler {
                    override fun onEmitStatus(time: Long, message: String?): Long {
                        if (!message.isNullOrBlank()) Log.i(TAG, message)
                        return 0L
                    }

                    override fun startup(): Long = 0L

                    override fun shutdown(): Long = 0L
                },
            )
            newController.startLoop(json, newSession.fd)
            check(newController.isRunning) { "Xray не запустился" }
            controller = newController
            _state.value = EngineState.Running(System.currentTimeMillis())
        }.onFailure {
            Log.e(TAG, "Xray start failed", it)
            runCatching { stopInternal() }
            _state.value = EngineState.Error(it.message ?: "Xray не запустился")
        }
    }

    override suspend fun stop() = withContext(Dispatchers.IO) { stopInternal() }

    private fun stopInternal() {
        controller?.let { runCatching { it.stopLoop() } }
        controller = null
        session?.close()
        session = null
        _state.value = EngineState.Idle
    }

    private companion object {
        const val TAG = "XrayTunnelEngine"
        const val TUN_ADDRESS = "10.111.0.2"
        const val TUN_MTU = 1500

        @Volatile
        private var envReady = false

        @Synchronized
        fun ensureCoreEnv(context: Context) {
            if (envReady) return
            Seq.setContext(context.applicationContext)
            val base = File(context.filesDir, "xray").apply { mkdirs() }
            Libv2ray.initCoreEnv(base.absolutePath, UUID.randomUUID().toString())
            envReady = true
        }
    }
}

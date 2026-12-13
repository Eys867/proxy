package com.freedpi.proxy.core.libbox

import android.util.Log
import com.freedpi.proxy.core.EngineConfig
import com.freedpi.proxy.core.EngineState
import com.freedpi.proxy.core.EngineType
import com.freedpi.proxy.core.TunnelEngine
import com.freedpi.proxy.service.tunnel.TunControl
import com.freedpi.proxy.service.tunnel.TunSession
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.SetupOptions
import io.nekohasekai.libbox.SystemProxyStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * FREE_VPN through sing-box (libbox.aar).
 *
 * [EngineConfig.rawConfig] must hold a complete sing-box JSON (see
 * [SingBoxConfig]). sing-box creates the TUN itself through [LibboxPlatform],
 * resolves DNS over DoH and runs the node outbound.
 */
class LibboxTunnelEngine(
    private val context: android.content.Context,
    private val tun: TunControl,
) : TunnelEngine {

    override val type: EngineType = EngineType.LIBBOX

    private val _state = MutableStateFlow<EngineState>(EngineState.Idle)
    override val state: StateFlow<EngineState> = _state.asStateFlow()

    private var server: CommandServer? = null
    private var session: TunSession? = null

    override fun isRunning(): Boolean = server != null

    override suspend fun start(config: EngineConfig): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val json = config.rawConfig?.takeIf { it.isNotBlank() }
                ?: error("Пустой конфиг sing-box")
            ensureSetup(context)
            Log.i(TAG, "config: $json")
            // A bad config makes the Go side panic and kills the whole process.
            // Check it here first: a wrong config becomes a normal error.
            Libbox.checkConfig(json)
            Log.i(TAG, "config accepted, starting the command server")

            val platform = LibboxPlatform(context, tun) { session = it }
            val handler = object : CommandServerHandler {
                override fun serviceStop() {
                    Log.i(TAG, "sing-box asked to stop")
                }

                override fun serviceReload() = Unit

                override fun getSystemProxyStatus(): SystemProxyStatus = SystemProxyStatus()

                override fun setSystemProxyEnabled(enabled: Boolean) = Unit

                override fun connectSSHAgent(): Int = -1

                override fun triggerNativeCrash() = error("native crash requested")

                override fun writeDebugMessage(message: String) {
                    Log.i(TAG, message)
                }
            }

            val newServer = CommandServer(handler, platform)
            Log.i(TAG, "command server created")
            newServer.start()
            Log.i(TAG, "command server started, loading the config")
            newServer.startOrReloadService(json, io.nekohasekai.libbox.OverrideOptions())
            Log.i(TAG, "config loaded, sing-box is running")
            server = newServer
            _state.value = EngineState.Running(System.currentTimeMillis())
        }.onFailure {
            Log.e(TAG, "sing-box start failed", it)
            runCatching { stopInternal() }
            _state.value = EngineState.Error(it.message ?: "sing-box не запустился")
        }
    }

    override suspend fun stop() = withContext(Dispatchers.IO) { stopInternal() }

    private fun stopInternal() {
        server?.let {
            runCatching { it.closeService() }
            runCatching { it.close() }
        }
        server = null
        session?.close()
        session = null
        _state.value = EngineState.Idle
    }

    private companion object {
        const val TAG = "LibboxTunnelEngine"

        @Volatile
        private var configured = false

        @Synchronized
        fun ensureSetup(context: android.content.Context) {
            if (configured) return
            // gomobile needs the app context to reach Java objects from Go.
            go.Seq.setContext(context.applicationContext)
            val filesDir = context.filesDir
            Libbox.setup(
                SetupOptions().apply {
                    basePath = filesDir.absolutePath
                    workingPath = File(filesDir, "sing-box").apply { mkdirs() }.absolutePath
                    tempPath = File(filesDir, "tmp").apply { mkdirs() }.absolutePath
                    fixAndroidStack = true
                    logMaxLines = 500
                    debug = true
                },
            )
            configured = true
        }
    }
}

package com.freedpi.proxy.core

import android.content.Context
import android.util.Log

/** A ready engine plus a flag that says whether it is a real native tunnel. */
data class EngineHandle(
    val engine: TunnelEngine,
    val stub: Boolean,
    val label: String,
)

/**
 * Builds the engine for the requested core.
 *
 * All three cores are compiled into the APK, so there is no reflection here:
 * LIBBOX uses libbox.aar, LIBV2RAY uses libv2ray.aar, BYEDPI is started by
 * [com.freedpi.proxy.service.byedpi.ByeDpiAdapters].
 */
object EngineProvider {

    private const val TAG = "EngineProvider"

    fun create(
        type: EngineType,
        context: Context,
        tun: com.freedpi.proxy.service.tunnel.TunControl,
    ): EngineHandle {
        val engine: TunnelEngine = when (type) {
            EngineType.LIBBOX -> com.freedpi.proxy.core.libbox.LibboxTunnelEngine(context.filesDir, tun)
            EngineType.LIBV2RAY -> com.freedpi.proxy.core.xray.XrayTunnelEngine(context, tun)
            EngineType.BYEDPI -> com.freedpi.proxy.core.xray.XrayTunnelEngine(context, tun)
        }
        Log.i(TAG, "engine for $type: ${engine.javaClass.simpleName}")
        return EngineHandle(engine, stub = false, label = type.name.lowercase())
    }
}

/** Placeholder used only when a core reported itself as missing. */
internal class MissingTunnelEngine(
    override val type: EngineType,
) : TunnelEngine {

    private val _state = kotlinx.coroutines.flow.MutableStateFlow<EngineState>(EngineState.Idle)
    override val state: kotlinx.coroutines.flow.StateFlow<EngineState> = _state

    override fun isRunning(): Boolean = false

    override suspend fun start(config: EngineConfig): Result<Unit> = Result.failure(
        IllegalStateException("Ядро ${type.name} не встроено в APK.")
    )

    override suspend fun stop() {
        _state.value = EngineState.Idle
    }
}

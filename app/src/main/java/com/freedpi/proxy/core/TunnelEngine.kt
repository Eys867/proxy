package com.freedpi.proxy.core

import kotlinx.coroutines.flow.StateFlow

/** Which native core drives the tunnel. */
enum class EngineType {
    LIBBOX,     // sing-box, app/libs/libbox.aar
    LIBV2RAY,   // Xray, app/libs/libv2ray.aar
    BYEDPI,     // byedpi helper, app/src/main/jniLibs/<abi>/libbyedpi.so
}

/** Everything a core needs to start. Real parsing arrives in a later step. */
data class EngineConfig(
    val type: EngineType,
    val socksPort: Int = 1080,
    val dnsServer: String? = null,
    val rawConfig: String? = null,
)

/** Lifecycle of a tunnel core, exposed to UI and the widget. */
sealed interface EngineState {
    data object Idle : EngineState
    data object Starting : EngineState
    data class Running(val sinceEpochMs: Long) : EngineState
    data class Error(val message: String) : EngineState
}

/**
 * Step 1 stub contract. Implementations appear later:
 * debug build -> [com.freedpi.proxy.core.StubTunnelEngine] (app/src/debug),
 * release build -> real JNI bridge over libbox / libv2ray / libbyedpi.
 */
interface TunnelEngine {
    val type: EngineType

    val state: StateFlow<EngineState>

    /** Loads native libraries and starts the tunnel. */
    suspend fun start(config: EngineConfig): Result<Unit>

    /** Stops the tunnel and releases native resources. */
    suspend fun stop()

    fun isRunning(): Boolean
}

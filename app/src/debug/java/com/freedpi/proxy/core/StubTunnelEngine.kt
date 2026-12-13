package com.freedpi.proxy.core

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Debug-only placeholder. It starts and stops without native code, so the
 * debug APK builds and runs before libbox.aar / libv2ray.aar / libbyedpi.so
 * are added. The release build never contains this class.
 */
class StubTunnelEngine(
    override val type: EngineType = EngineType.LIBBOX,
) : TunnelEngine {

    private val _state = MutableStateFlow<EngineState>(EngineState.Idle)
    override val state: StateFlow<EngineState> = _state.asStateFlow()

    override fun isRunning(): Boolean = _state.value is EngineState.Running

    override suspend fun start(config: EngineConfig): Result<Unit> = runCatching {
        Log.i(TAG, "stub start: type=$type socks=${config.socksPort}")
        _state.update { EngineState.Starting }
        _state.update { EngineState.Running(sinceEpochMs = System.currentTimeMillis()) }
    }

    override suspend fun stop() {
        Log.i(TAG, "stub stop")
        _state.update { EngineState.Idle }
    }

    private companion object {
        const val TAG = "StubTunnelEngine"
    }
}

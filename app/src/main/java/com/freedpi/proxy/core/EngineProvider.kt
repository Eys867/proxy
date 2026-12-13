package com.freedpi.proxy.core

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A ready engine plus a flag that says whether it is a real native tunnel. */
data class EngineHandle(
    val engine: TunnelEngine,
    val stub: Boolean,
    val label: String,
)

/**
 * Builds the engine for the requested core.
 *
 * Order: real native bridge (only when its .so / .aar is in the APK) ->
 * debug stub -> missing-engine placeholder that fails to start. This keeps the
 * debug APK usable before libbox.aar / libv2ray.aar arrive and never reports a
 * fake connection in a build where no core exists.
 */
object EngineProvider {

    private const val TAG = "EngineProvider"

    private val nativeClasses = mapOf(
        EngineType.LIBBOX to "com.freedpi.proxy.core.libbox.LibboxTunnelEngine",
        EngineType.LIBV2RAY to "com.freedpi.proxy.core.xray.XrayTunnelEngine",
        EngineType.BYEDPI to "com.freedpi.proxy.core.byedpi.ByeDpiTunnelEngine",
    )

    fun create(type: EngineType): EngineHandle {
        native(type)?.let { return EngineHandle(it, stub = false, label = type.name.lowercase()) }
        stub(type)?.let { return EngineHandle(it, stub = true, label = "stub") }
        Log.w(TAG, "no tunnel core for $type: the service will report an error")
        return EngineHandle(MissingTunnelEngine(type), stub = true, label = "missing")
    }

    private fun native(type: EngineType): TunnelEngine? {
        val className = nativeClasses[type] ?: return null
        val libraryPresent = when (type) {
            EngineType.LIBBOX -> NativeLibraries.isLoadable(NativeLibraries.LIBBOX)
            EngineType.LIBV2RAY -> NativeLibraries.isLoadable(NativeLibraries.LIBV2RAY)
            EngineType.BYEDPI -> NativeLibraries.isLoadable(NativeLibraries.BYEDPI)
        }
        if (!libraryPresent) return null
        return runCatching {
            Class.forName(className).getDeclaredConstructor().newInstance() as TunnelEngine
        }.onFailure {
            Log.w(TAG, "native engine $className is missing: ${it.message}")
        }.getOrNull()
    }

    /** The debug stub lives only in the debug source set, so it is loaded by name. */
    private fun stub(type: EngineType): TunnelEngine? = runCatching {
        Class.forName("com.freedpi.proxy.core.StubTunnelEngine")
            .getDeclaredConstructor(EngineType::class.java)
            .newInstance(type) as TunnelEngine
    }.onFailure {
        Log.i(TAG, "no stub engine in this build: ${it.message}")
    }.getOrNull()
}

/** Placeholder for release builds without a native core: start always fails. */
internal class MissingTunnelEngine(
    override val type: EngineType,
) : TunnelEngine {

    private val _state = MutableStateFlow<EngineState>(EngineState.Idle)
    override val state: StateFlow<EngineState> = _state.asStateFlow()

    override fun isRunning(): Boolean = false

    override suspend fun start(config: EngineConfig): Result<Unit> = Result.failure(
        IllegalStateException("Tunnel core is not bundled (${type.name}). Add app/libs/*.aar.")
    )

    override suspend fun stop() {
        _state.value = EngineState.Idle
    }
}

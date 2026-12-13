package com.freedpi.proxy.service.byedpi

import android.util.Log
import com.freedpi.proxy.core.byedpi.ByeDpiNative
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Bridge to the native ByeDPI helper (ciadpi inside libbyedpi.so).
 *
 * The helper listens on 127.0.0.1:[PORT] as a socks5 proxy. The TUN is moved
 * by sing-box in front of it, so this class only starts and stops ciadpi.
 */
interface ByeDpiAdapter {
    /** Short name for the state detail. */
    val label: String

    /** True when the native helper is absent and nothing is launched. */
    val stub: Boolean

    val available: Boolean

    fun isRunning(): Boolean

    suspend fun start(preset: AntiDpiPreset, dohUrl: String): Result<Unit>

    suspend fun stop()
}

object ByeDpiAdapters {
    const val PORT = 1081

    fun create(): ByeDpiAdapter =
        if (ByeDpiNative.available) {
            NativeByeDpiAdapter()
        } else {
            Log.w("ByeDpiAdapters", "libbyedpi.so is missing: ANTI_DPI runs in stub mode")
            StubByeDpiAdapter()
        }
}

/** Debug-safe placeholder: reports success but starts no native process and no TUN. */
class StubByeDpiAdapter : ByeDpiAdapter {
    override val label = "ByeDPI: заглушка"
    override val stub = true
    override val available = false

    @Volatile
    private var started = false

    override fun isRunning(): Boolean = started

    override suspend fun start(preset: AntiDpiPreset, dohUrl: String): Result<Unit> {
        Log.i("StubByeDpiAdapter", "stub start: preset=${preset.wire} doh=$dohUrl")
        started = true
        return Result.success(Unit)
    }

    override suspend fun stop() {
        started = false
    }
}

/** Real adapter: runs ciadpi in this process through [ByeDpiNative]. */
class NativeByeDpiAdapter : ByeDpiAdapter {
    override val label = "ByeDPI"
    override val stub = false
    override val available = true

    @Volatile
    private var running = false

    @Volatile
    private var exitCode: Int? = null

    private var worker: Thread? = null

    override fun isRunning(): Boolean = running

    override suspend fun start(preset: AntiDpiPreset, dohUrl: String): Result<Unit> {
        if (running) return Result.success(Unit)
        exitCode = null

        val args = buildList {
            add("ciadpi")
            add("-i")
            add("127.0.0.1")
            add("-p")
            add(ByeDpiAdapters.PORT.toString())
            addAll(preset.args)
        }.toTypedArray()

        running = true
        worker = thread(name = "byedpi", isDaemon = true) {
            val code = ByeDpiNative.start(args)
            exitCode = code
            running = false
            Log.i("NativeByeDpiAdapter", "ciadpi exited with $code")
        }

        // ciadpi opens the socks port almost at once; wait for it or fail.
        repeat(PORT_WAIT_STEPS) {
            if (isPortOpen()) return Result.success(Unit)
            if (!running) {
                val code = exitCode
                return Result.failure(
                    IllegalStateException("ByeDPI не запустился (код $code). Проверьте пресет."),
                )
            }
            Thread.sleep(PORT_WAIT_STEP_MS)
        }
        stop()
        return Result.failure(IllegalStateException("ByeDPI не открыл порт ${ByeDpiAdapters.PORT}"))
    }

    override suspend fun stop() {
        if (running || worker != null) {
            runCatching { ByeDpiNative.stop() }
        }
        worker?.join(STOP_WAIT_MS)
        worker = null
        running = false
    }

    private fun isPortOpen(): Boolean = runCatching {
        Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", ByeDpiAdapters.PORT), SOCKET_TIMEOUT_MS)
        }
        true
    }.getOrDefault(false)

    private companion object {
        const val PORT_WAIT_STEPS = 20
        const val PORT_WAIT_STEP_MS = 100L
        const val SOCKET_TIMEOUT_MS = 300
        const val STOP_WAIT_MS = 1_000L
    }
}

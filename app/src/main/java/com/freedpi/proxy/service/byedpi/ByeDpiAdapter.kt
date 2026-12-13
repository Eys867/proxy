package com.freedpi.proxy.service.byedpi

import android.util.Log
import com.freedpi.proxy.core.NativeLibraries
import com.freedpi.proxy.service.dns.DohServers
import com.freedpi.proxy.service.tunnel.TunSession

/**
 * Bridge to the native ByeDPI helper.
 *
 * The helper listens on 127.0.0.1:[SOCKS_PORT] and needs a tun2socks bridge for
 * the TUN device. Until `libbyedpi.so` ships, [StubByeDpiAdapter] is returned and
 * no TUN is created, so traffic is never blackholed.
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

    /** Hands the TUN descriptor to tun2socks. */
    fun attachTun(session: TunSession): Result<Unit>
}

object ByeDpiAdapters {
    const val SOCKS_PORT = 1080

    fun create(): ByeDpiAdapter =
        if (NativeLibraries.isLoadable(NativeLibraries.BYEDPI)) {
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

    override fun attachTun(session: TunSession): Result<Unit> =
        Result.failure(IllegalStateException("tun2socks is not linked"))
}

/**
 * Real adapter. It declares the JNI entry points only; the shared library must
 * provide them. Any missing symbol becomes a normal [Result.failure], never a crash.
 */
class NativeByeDpiAdapter : ByeDpiAdapter {
    override val label = "ByeDPI"
    override val stub = false
    override val available = true

    @Volatile
    private var running = false

    override fun isRunning(): Boolean = running

    override suspend fun start(preset: AntiDpiPreset, dohUrl: String): Result<Unit> = runCatching {
        val args = mutableListOf("-p", ByeDpiAdapters.SOCKS_PORT.toString())
        args += preset.args
        if (DohServers.isUsable(dohUrl)) {
            args += "--doh"
            args += dohUrl
        }
        val code = nativeStart(args.toTypedArray())
        check(code == 0) { "byedpi exited with code $code" }
        running = true
    }

    override suspend fun stop() {
        if (running) {
            runCatching { nativeStop() }
        }
        running = false
    }

    override fun attachTun(session: TunSession): Result<Unit> = runCatching {
        check(nativeTun2Socks(session.fd)) { "tun2socks refused the descriptor" }
    }

    private external fun nativeStart(args: Array<String>): Int

    private external fun nativeStop()

    private external fun nativeTun2Socks(fd: Int): Boolean
}

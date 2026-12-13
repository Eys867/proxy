package com.freedpi.proxy.service.tunnel

import android.net.VpnService
import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * TUN access for the runners. Implemented by the service, so runners never touch
 * [android.net.VpnService] directly and the file descriptor stays owned in one place.
 */
interface TunControl {
    /** Builds and establishes the TUN device, or returns null when the system refused it. */
    fun establish(configure: VpnService.Builder.() -> Unit): TunSession?

    /** Excludes one socket of the core from the tunnel, so its traffic goes direct. */
    fun protect(fd: Int): Boolean
}

/**
 * One TUN device: reader, writer and the descriptor.
 * [close] is safe to call more than once and from any thread.
 */
class TunSession(private val pfd: ParcelFileDescriptor) {

    val input = FileInputStream(pfd.fileDescriptor)
    val output = FileOutputStream(pfd.fileDescriptor)

    /** Raw descriptor, needed by a native tun2socks bridge. */
    val fd: Int get() = pfd.fd

    /** Keeps the descriptor reachable for engines that hand the fd to native code. */
    val parcel: ParcelFileDescriptor get() = pfd

    @Volatile
    private var closed = false

    fun close() {
        if (closed) return
        closed = true
        runCatching { input.close() }
        runCatching { output.close() }
        runCatching { pfd.close() }
    }
}

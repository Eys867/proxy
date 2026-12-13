package com.freedpi.proxy.core.byedpi

/**
 * JNI entry points of libbyedpi.so.
 *
 * The library contains ciadpi (ByeDPI) itself plus a small glue file
 * (`app/src/main/cpp/byedpi_jni.c`). [start] blocks until the proxy stops, so
 * call it from a background thread.
 */
object ByeDpiNative {

    val available: Boolean by lazy {
        runCatching { System.loadLibrary("byedpi") }.isSuccess
    }

    /** Blocking start. Returns the ciadpi exit code, or -1 when the call failed. */
    fun start(args: Array<String>): Int =
        if (available) runCatching { nativeStart(args) }.getOrDefault(-1) else -1

    /** Asks the listening socket to shut down. */
    fun stop(): Int =
        if (available) runCatching { nativeStop() }.getOrDefault(-1) else -1

    private external fun nativeStart(args: Array<String>): Int

    private external fun nativeStop(): Int
}

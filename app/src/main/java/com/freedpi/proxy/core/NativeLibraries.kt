package com.freedpi.proxy.core

/**
 * Names of the native artifacts this app expects in the final APK.
 * Step 1 only checks presence; nothing is loaded yet.
 */
object NativeLibraries {
    const val LIBBOX = "libbox"
    const val LIBV2RAY = "libv2ray"
    const val BYEDPI = "byedpi"

    val all = listOf(LIBBOX, LIBV2RAY, BYEDPI)

    /** Returns true when the library can be loaded on this device. */
    fun isLoadable(name: String): Boolean = runCatching {
        System.loadLibrary(name)
        true
    }.getOrDefault(false)

    /** Debug helper: which cores are actually present. */
    fun report(): Map<String, Boolean> = all.associateWith(::isLoadable)
}

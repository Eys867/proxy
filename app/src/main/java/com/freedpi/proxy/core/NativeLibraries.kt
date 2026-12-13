package com.freedpi.proxy.core

/**
 * Names of the native artifacts this app expects in the final APK.
 * Step 1 only checks presence; nothing is loaded yet.
 */
object NativeLibraries {
    // System.loadLibrary adds the "lib" prefix and the ".so" suffix itself, so
    // these are the real file names without them:
    // libbox.so, libgojni.so (Xray), libbyedpi.so.
    const val LIBBOX = "box"
    const val LIBV2RAY = "gojni"
    const val BYEDPI = "byedpi"

    // Xray (LIBV2RAY) is not shipped yet: sing-box serves every protocol, and
    // both gomobile AARs in one process crash. It must not count as missing.
    val all = listOf(LIBBOX, BYEDPI)

    /** Returns true when the library can be loaded on this device. */
    fun isLoadable(name: String): Boolean = runCatching {
        System.loadLibrary(name)
        true
    }.getOrDefault(false)

    /** Debug helper: which cores are actually present. */
    fun report(): Map<String, Boolean> = all.associateWith(::isLoadable)
}

package com.freedpi.proxy.service

/**
 * The four states of the tunnel. Exactly one is active at a time.
 * [wire] is the stable value used in intents, broadcasts and preferences.
 */
enum class BypassMode(val wire: String) {
    /** Tunnel fully stopped. */
    OFF("off"),

    /** Whole traffic through the best subscription node (libbox / libv2ray). */
    FREE_VPN("free_vpn"),

    /** Only DNS is captured and answered over DoH, everything else is direct. */
    SMART_DNS("smart_dns"),

    /** Native ByeDPI helper as a local proxy, DoH on top. */
    ANTI_DPI("anti_dpi"),
    ;

    companion object {
        fun fromWire(value: String?): BypassMode =
            entries.firstOrNull { it.wire == value } ?: OFF
    }
}

/** Pipeline stage of the current mode. */
enum class BypassPhase { IDLE, STARTING, CONNECTED, STOPPING, ERROR }

/** Where the active node list came from: subscription path or local cache. */
enum class BypassBadge { CDN, RAW, CACHE, STALE }

package com.freedpi.proxy.service

import com.freedpi.proxy.service.byedpi.AntiDpiPreset
import com.freedpi.proxy.service.dns.DohServers

/**
 * One snapshot of the tunnel, shared by the service, the UI, the widget and
 * the quick settings tile.
 *
 * @param mode selected mode, [BypassMode.OFF] when the user stopped the tunnel.
 * @param phase what the service is doing right now.
 * @param latencyMs last measured latency in milliseconds (node TCP ping or DoH round trip).
 * @param badge where the node list came from; null for modes without subscriptions.
 * @param error user-readable error text, null when there is no error.
 * @param detail short adapter/node description, for example "vless-reality · stub".
 * @param reconnectToken grows on every forced reconnect, so the UI can react once.
 */
data class BypassState(
    val mode: BypassMode = BypassMode.OFF,
    val phase: BypassPhase = BypassPhase.IDLE,
    val latencyMs: Int? = null,
    val badge: BypassBadge? = null,
    val error: String? = null,
    val detail: String? = null,
    val preset: AntiDpiPreset = AntiDpiPreset.MEDIUM,
    val dohUrl: String = DohServers.CLOUDFLARE,
    val since: Long = 0L,
    val reconnectToken: Long = 0L,
) {
    val isActive: Boolean
        get() = phase == BypassPhase.STARTING || phase == BypassPhase.CONNECTED
}

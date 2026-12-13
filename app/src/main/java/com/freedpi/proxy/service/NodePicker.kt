package com.freedpi.proxy.service

import com.freedpi.proxy.data.db.ProxyNodeDao
import com.freedpi.proxy.data.db.ProxyNodeEntity
import com.freedpi.proxy.data.subscriptions.MirrorTag
import com.freedpi.proxy.data.subscriptions.SubscriptionManager

/**
 * Chooses the node for FREE_VPN from the Room mirror of the subscriptions.
 *
 * A refresh runs once per start, so the badge shows the real source (CDN / RAW)
 * or the cache. Failover then works on stored rows only and needs no network.
 */
class NodePicker(
    private val manager: SubscriptionManager,
    private val nodeDao: ProxyNodeDao,
) {

    data class Pick(val node: ProxyNodeEntity, val latencyMs: Int?)

    @Volatile
    var lastBadge: BypassBadge = BypassBadge.CACHE
        private set

    /** Refreshes all sources and returns the badge of the freshest answer. */
    suspend fun refreshBadge(): BypassBadge {
        val results = runCatching { manager.refreshAll() }.getOrElse { emptyList() }
        val badge = when {
            results.isEmpty() -> BypassBadge.CACHE
            results.all { it.nodes.isEmpty() } -> BypassBadge.STALE
            results.any { !it.fromCache && !it.isStale && it.sourceTag == MirrorTag.RAW } -> BypassBadge.RAW
            results.any { !it.fromCache && !it.isStale && it.sourceTag == MirrorTag.CDN } -> BypassBadge.CDN
            results.any { it.isStale } -> BypassBadge.STALE
            else -> BypassBadge.CACHE
        }
        lastBadge = badge
        return badge
    }

    /** Best living node, never one of [excluded]. Null when everything is used or dead. */
    suspend fun best(excluded: Set<String>): Pick? {
        val alive = nodeDao.getBest(ALIVE_WINDOW).filter { it.id !in excluded }
        // A failed ping must not block the tunnel: try stored nodes anyway.
        val any = nodeDao.getAny(ALL_NODES).filter { it.id !in excluded }
        android.util.Log.i(
            "NodePicker",
            "alive=${alive.size} any=${any.size} excluded=${excluded.size} first=${any.firstOrNull()?.let { it.protocol + "/" + it.host }}",
        )
        val node = alive.firstOrNull()
            ?: any.firstOrNull()
            ?: return null
        return Pick(node, node.lastLatencyMs)
    }

    private companion object {
        const val ALIVE_WINDOW = 20
        const val ALL_NODES = 200
    }
}

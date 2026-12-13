package com.freedpi.proxy.data.subscriptions

import com.freedpi.proxy.data.db.ProxyNodeEntity

/** Where a mirror sits in the failover chain. `CACHE` means the local Room cache. */
enum class MirrorTag { RAW, CDN, CACHE }

/** One mirror URL of one source. */
data class MirrorCandidate(
    val url: String,
    val tag: MirrorTag,
    val isPrimary: Boolean = false,
)

/** Protocols this app keeps. Everything else is filtered out. */
enum class NodeProtocol(val wireName: String) {
    VLESS_REALITY("vless-reality"),
    VLESS_WS("vless-ws"),
    VMESS_WS("vmess-ws"),
    TROJAN("trojan"),
    HYSTERIA2("hysteria2"),
    TUIC("tuic"),
}

/** A node parsed from a subscription body, before it is stored in Room. */
data class ParsedNode(
    val protocol: NodeProtocol,
    val rawUri: String,
    val host: String,
    val port: Int,
    val remark: String? = null,
)

/**
 * Result of one refresh attempt.
 *
 * @param usedMirror mirror URL that answered, or null when every mirror failed.
 * @param sourceTag RAW / CDN for a live answer, CACHE when the local cache is used.
 * @param nodes stored nodes of the source (fresh, cached, or the stale cache).
 * @param fromCache true when the body did not come from the current fetch.
 * @param isStale true when all mirrors failed and old cache is returned.
 * @param errorSummary short text for the UI, null on a clean success.
 */
data class MirrorFetchResult(
    val sourceId: String,
    val usedMirror: String?,
    val sourceTag: MirrorTag,
    val nodes: List<ProxyNodeEntity>,
    val fromCache: Boolean,
    val isStale: Boolean,
    val errorSummary: String?,
)

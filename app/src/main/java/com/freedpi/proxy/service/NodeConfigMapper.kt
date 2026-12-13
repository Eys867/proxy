package com.freedpi.proxy.service

import com.freedpi.proxy.core.EngineConfig
import com.freedpi.proxy.core.EngineHandle
import com.freedpi.proxy.core.EngineType
import com.freedpi.proxy.data.db.ProxyNodeEntity

/**
 * Turns a stored node into an engine request.
 *
 * The URI stays raw on purpose: the core adapter parses it, so a new protocol
 * needs no change here. [rawConfig] therefore holds the original `vless://` /
 * `vmess://` / ... URI.
 */
object NodeConfigMapper {

    const val LOCAL_SOCKS_PORT = 1080

    /** Which core can serve this protocol. */
    fun engineTypeFor(node: ProxyNodeEntity): EngineType = when (node.protocol) {
        "hysteria2", "tuic" -> EngineType.LIBBOX
        "vless-reality", "vless-ws", "vmess-ws", "trojan" -> EngineType.LIBV2RAY
        else -> EngineType.LIBBOX
    }

    fun toConfig(node: ProxyNodeEntity, type: EngineType): EngineConfig = EngineConfig(
        type = type,
        socksPort = LOCAL_SOCKS_PORT,
        dnsServer = null,
        rawConfig = node.rawUri,
    )

    /** Short line for the state detail, for example "vless-reality · host · stub". */
    fun describe(handle: EngineHandle, node: ProxyNodeEntity): String =
        "${node.protocol} · ${node.host} · ${handle.label}"
}

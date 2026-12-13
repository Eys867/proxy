package com.freedpi.proxy.service

import com.freedpi.proxy.core.EngineConfig
import com.freedpi.proxy.core.EngineHandle
import com.freedpi.proxy.core.EngineType
import com.freedpi.proxy.core.libbox.SingBoxConfig
import com.freedpi.proxy.core.xray.XrayConfig
import com.freedpi.proxy.data.db.ProxyNodeEntity

/**
 * Turns a stored node into an engine request.
 *
 * Each core parses the share link itself and gets a full JSON config:
 * sing-box for hysteria2 / tuic / anything sing-box supports, Xray for
 * vless / vmess / trojan.
 */
object NodeConfigMapper {

    const val LOCAL_SOCKS_PORT = 1080

    /**
     * sing-box serves every supported protocol. Xray (libv2ray) is not used at
     * runtime yet: both AARs bundle the gomobile `go` runtime, and loading the
     * Xray copy crashed on a real device. Xray needs its own process first.
     */
    fun engineTypeFor(node: ProxyNodeEntity): EngineType = EngineType.LIBBOX

    fun toConfig(node: ProxyNodeEntity, type: EngineType): EngineConfig = EngineConfig(
        type = type,
        socksPort = LOCAL_SOCKS_PORT,
        dnsServer = null,
        rawConfig = when (type) {
            EngineType.LIBV2RAY -> XrayConfig.forNode(node).toString()
            else -> SingBoxConfig.forNode(node).toString()
        },
    )

    /** Short line for the state detail, for example "vless-reality · host · libv2ray". */
    fun describe(handle: EngineHandle, node: ProxyNodeEntity): String =
        "${node.protocol} · ${node.host} · ${handle.label}"
}

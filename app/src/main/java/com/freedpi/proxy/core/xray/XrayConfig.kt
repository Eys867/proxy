package com.freedpi.proxy.core.xray

import com.freedpi.proxy.data.db.ProxyNodeEntity
import com.freedpi.proxy.core.libbox.UriParts
import com.freedpi.proxy.core.libbox.VmessLink
import org.json.JSONArray
import org.json.JSONObject

/**
 * Builds an Xray JSON config for the node URI.
 *
 * libv2ray starts the core with the TUN descriptor, so the config has a `tun`
 * inbound and one proxy outbound. DNS is resolved by the core itself.
 */
object XrayConfig {

    fun forNode(node: ProxyNodeEntity): JSONObject {
        val outbound = when (node.protocol) {
            "vless-reality", "vless-ws" -> vless(node)
            "vmess-ws" -> vmess(node)
            "trojan" -> trojan(node)
            else -> throw IllegalArgumentException("Xray не поддерживает ${node.protocol}")
        }

        return JSONObject()
            .put("log", JSONObject().put("loglevel", "warning"))
            .put("dns", JSONObject().put("servers", JSONArray().put("1.1.1.1").put("8.8.8.8")))
            .put(
                "inbounds",
                JSONArray().put(
                    JSONObject()
                        .put("tag", "tun")
                        .put("protocol", "tun")
                        .put("settings", JSONObject().put("name", "xray0").put("MTU", 1500).put("userLevel", 8))
                        .put(
                            "sniffing",
                            JSONObject()
                                .put("enabled", true)
                                .put("destOverride", JSONArray().put("http").put("tls").put("quic")),
                        ),
                ),
            )
            .put(
                "outbounds",
                JSONArray()
                    .put(outbound)
                    .put(JSONObject().put("protocol", "freedom").put("tag", "direct")),
            )
            .put(
                "routing",
                JSONObject()
                    .put("domainStrategy", "AsIs")
                    .put(
                        "rules",
                        JSONArray().put(
                            JSONObject()
                                .put("type", "field")
                                .put("ip", JSONArray().put("geoip:private"))
                                .put("outboundTag", "direct"),
                        ),
                    ),
            )
    }

    // --------------------------------------------------------------- outbounds ---

    private fun vless(node: ProxyNodeEntity): JSONObject {
        val uri = UriParts(node.rawUri) ?: error("Плохая ссылка VLESS")
        val user = JSONObject().put("id", uri.user).put("encryption", "none")
        uri.query["flow"]?.takeIf { it.isNotBlank() }?.let { user.put("flow", it) }
        val stream = streamSettings(uri)
        return JSONObject()
            .put("tag", "proxy")
            .put("protocol", "vless")
            .put(
                "settings",
                JSONObject().put(
                    "vnext",
                    JSONArray().put(
                        JSONObject()
                            .put("address", uri.host)
                            .put("port", uri.port)
                            .put("users", JSONArray().put(user)),
                    ),
                ),
            )
            .put("streamSettings", stream)
    }

    private fun vmess(node: ProxyNodeEntity): JSONObject {
        val fields = VmessLink.parse(node.rawUri) ?: error("Плохая ссылка VMess")
        val stream = JSONObject()
            .put("network", "ws")
            .put("security", if (fields.tls) "tls" else "none")
            .put(
                "wsSettings",
                JSONObject()
                    .put("path", fields.path.ifBlank { "/" })
                    .put("headers", JSONObject().put("Host", fields.wsHost.ifBlank { fields.host })),
            )
        if (fields.tls) {
            stream.put(
                "tlsSettings",
                JSONObject()
                    .put("serverName", fields.sni.ifBlank { fields.wsHost.ifBlank { fields.host } })
                    .put("fingerprint", "chrome"),
            )
        }
        return JSONObject()
            .put("tag", "proxy")
            .put("protocol", "vmess")
            .put(
                "settings",
                JSONObject().put(
                    "vnext",
                    JSONArray().put(
                        JSONObject()
                            .put("address", fields.host)
                            .put("port", fields.port)
                            .put(
                                "users",
                                JSONArray().put(
                                    JSONObject()
                                        .put("id", fields.id)
                                        .put("security", "auto")
                                        .put("alterId", 0),
                                ),
                            ),
                    ),
                ),
            )
            .put("streamSettings", stream)
    }

    private fun trojan(node: ProxyNodeEntity): JSONObject {
        val uri = UriParts(node.rawUri) ?: error("Плохая ссылка Trojan")
        return JSONObject()
            .put("tag", "proxy")
            .put("protocol", "trojan")
            .put(
                "settings",
                JSONObject().put(
                    "servers",
                    JSONArray().put(
                        JSONObject()
                            .put("address", uri.host)
                            .put("port", uri.port)
                            .put("password", uri.user),
                    ),
                ),
            )
            .put(
                "streamSettings",
                JSONObject()
                    .put("network", "tcp")
                    .put("security", "tls")
                    .put(
                        "tlsSettings",
                        JSONObject()
                            .put("serverName", uri.query["sni"] ?: uri.host)
                            .put("fingerprint", uri.query["fp"] ?: "chrome"),
                    ),
            )
    }

    private fun streamSettings(uri: UriParts): JSONObject {
        val network = uri.query["type"] ?: "tcp"
        val security = uri.query["security"] ?: "none"
        val stream = JSONObject().put("network", network).put("security", security)

        if (network == "ws") {
            stream.put(
                "wsSettings",
                JSONObject()
                    .put("path", uri.query["path"] ?: "/")
                    .put("headers", JSONObject().put("Host", uri.query["host"] ?: uri.host)),
            )
        }
        if (network == "grpc") {
            stream.put("grpcSettings", JSONObject().put("serviceName", uri.query["serviceName"] ?: ""))
        }

        when (security) {
            "reality" -> stream.put(
                "realitySettings",
                JSONObject()
                    .put("serverName", uri.query["sni"] ?: uri.host)
                    .put("fingerprint", uri.query["fp"] ?: "chrome")
                    .put("publicKey", uri.query["pbk"].orEmpty())
                    .put("shortId", uri.query["sid"].orEmpty())
                    .put("spiderX", uri.query["spx"] ?: "/"),
            )
            "tls" -> stream.put(
                "tlsSettings",
                JSONObject()
                    .put("serverName", uri.query["sni"] ?: uri.query["host"] ?: uri.host)
                    .put("fingerprint", uri.query["fp"] ?: "chrome")
                    .put("allowInsecure", uri.query["allowInsecure"] == "1"),
            )
        }
        return stream
    }
}

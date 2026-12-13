package com.freedpi.proxy.core.libbox

import com.freedpi.proxy.data.db.ProxyNodeEntity
import org.json.JSONArray
import org.json.JSONObject

/**
 * Builds sing-box JSON from a stored node URI.
 *
 * The app owns the TUN; sing-box gets a `tun` inbound and the node as the only
 * proxy outbound. [frontConfig] builds the same file with a socks outbound, so
 * another core (Xray, ByeDPI) can sit behind the TUN.
 */
object SingBoxConfig {

    private const val TUN_ADDRESS = "172.19.0.1/30"
    private const val TUN_MTU = 1500

    val DOH_URL = "https://1.1.1.1/dns-query"

    fun forNode(node: ProxyNodeEntity): JSONObject {
        val outbound = outboundFor(node)
            ?: throw IllegalArgumentException("Не поддержано ядром: ${node.protocol}")
        return base(JSONArray().put(outbound))
    }

    /** sing-box only moves packets between the TUN and a local socks server. */
    fun front(socksPort: Int): JSONObject = base(
        JSONArray().put(
            JSONObject()
                .put("type", "socks")
                .put("tag", "proxy")
                .put("server", "127.0.0.1")
                .put("server_port", socksPort)
                .put("version", "5"),
        )
    )

    private fun base(proxyOutbounds: JSONArray): JSONObject = JSONObject().apply {
        put("log", JSONObject().put("level", "info").put("timestamp", true))
        // sing-box 1.14 removed the legacy server strings, so use typed entries.
        put(
            "dns",
            JSONObject()
                .put(
                    "servers",
                    JSONArray()
                        .put(
                            JSONObject()
                                .put("type", "https")
                                .put("tag", "remote")
                                .put("server", "1.1.1.1")
                                .put("detour", "proxy"),
                        )
                        .put(JSONObject().put("type", "local").put("tag", "local")),
                )
                .put("final", "remote"),
        )
        put(
            "inbounds",
            JSONArray().put(
                JSONObject()
                    .put("type", "tun")
                    .put("tag", "tun-in")
                    .put("address", JSONArray().put(TUN_ADDRESS))
                    .put("mtu", TUN_MTU)
                    .put("auto_route", true)
                    .put("strict_route", false)
                    .put("stack", "mixed"),
            ),
        )
        put(
            "outbounds",
            proxyOutbounds
                .put(JSONObject().put("type", "direct").put("tag", "direct")),
        )
        put(
            "route",
            JSONObject()
                .put("auto_detect_interface", true)
                .put("final", "proxy")
                .put(
                    "rules",
                    JSONArray()
                        .put(JSONObject().put("action", "sniff"))
                        .put(JSONObject().put("protocol", "dns").put("action", "hijack-dns")),
                ),
        )
    }

    // --------------------------------------------------------------- outbounds ---

    private fun outboundFor(node: ProxyNodeEntity): JSONObject? =
        when (node.protocol) {
            "vless-reality", "vless-ws" -> vless(node)
            "vmess-ws" -> vmess(node)
            "trojan" -> trojan(node)
            "hysteria2" -> hysteria2(node)
            "tuic" -> tuic(node)
            else -> null
        }

    private fun vless(node: ProxyNodeEntity): JSONObject? {
        val uri = UriParts(node.rawUri) ?: return null
        val tls = tlsFor(uri)
        return JSONObject()
            .put("type", "vless")
            .put("tag", "proxy")
            .put("server", uri.host)
            .put("server_port", uri.port)
            .put("uuid", uri.user)
            // sing-box rejects the client-only `-udp443` suffix, so drop it.
            .apply { uri.query["flow"]?.replace("-udp443", "")?.takeIf { it.isNotBlank() }?.let { put("flow", it) } }
            .put("tls", tls)
            .apply { transportFor(uri)?.let { put("transport", it) } }
    }

    private fun vmess(node: ProxyNodeEntity): JSONObject? {
        val fields = VmessLink.parse(node.rawUri) ?: return null
        val tls = JSONObject().put("enabled", fields.tls).apply {
            if (fields.tls) {
                put("server_name", fields.sni.ifBlank { fields.host })
                put("utls", JSONObject().put("enabled", true).put("fingerprint", "chrome"))
            }
        }
        return JSONObject()
            .put("type", "vmess")
            .put("tag", "proxy")
            .put("server", fields.host)
            .put("server_port", fields.port)
            .put("uuid", fields.id)
            .put("security", "auto")
            .put("alter_id", 0)
            .put("tls", tls)
            .put(
                "transport",
                JSONObject()
                    .put("type", "ws")
                    .put("path", fields.path.ifBlank { "/" })
                    .put("headers", JSONObject().put("Host", fields.wsHost.ifBlank { fields.host })),
            )
    }

    private fun trojan(node: ProxyNodeEntity): JSONObject? {
        val uri = UriParts(node.rawUri) ?: return null
        return JSONObject()
            .put("type", "trojan")
            .put("tag", "proxy")
            .put("server", uri.host)
            .put("server_port", uri.port)
            .put("password", uri.user)
            .put("tls", tlsFor(uri))
            .apply { transportFor(uri)?.let { put("transport", it) } }
    }

    private fun hysteria2(node: ProxyNodeEntity): JSONObject? {
        val uri = UriParts(node.rawUri) ?: return null
        val tls = JSONObject()
            .put("enabled", true)
            .put("server_name", uri.query["sni"] ?: uri.host)
            .put("alpn", JSONArray().put("h3"))
        if (uri.query["insecure"] == "1" || uri.query["allowInsecure"] == "1") tls.put("insecure", true)
        return JSONObject()
            .put("type", "hysteria2")
            .put("tag", "proxy")
            .put("server", uri.host)
            .put("server_port", uri.port)
            .put("password", uri.user)
            .put("tls", tls)
    }

    private fun tuic(node: ProxyNodeEntity): JSONObject? {
        val uri = UriParts(node.rawUri) ?: return null
        val parts = uri.user.split(":", limit = 2)
        return JSONObject()
            .put("type", "tuic")
            .put("tag", "proxy")
            .put("server", uri.host)
            .put("server_port", uri.port)
            .put("uuid", parts.firstOrNull().orEmpty())
            .put("password", parts.getOrNull(1).orEmpty())
            .put(
                "tls",
                JSONObject()
                    .put("enabled", true)
                    .put("server_name", uri.query["sni"] ?: uri.host)
                    .put("alpn", JSONArray().put("h3")),
            )
    }

    private fun tlsFor(uri: UriParts): JSONObject = JSONObject().apply {
        val security = uri.query["security"]
        // `security=none` (ws without TLS) and plain port 80 must stay readable.
        val enabled = security == "tls" || security == "reality" || (security == null && uri.port != 80)
        put("enabled", enabled)
        if (!enabled) return@apply
        put("server_name", uri.query["sni"] ?: uri.query["host"] ?: uri.host)
        put("utls", JSONObject().put("enabled", true).put("fingerprint", uri.query["fp"] ?: "chrome"))
        uri.query["alpn"]?.split(",")?.filter { it.isNotBlank() }?.let { put("alpn", JSONArray(it)) }
        if (uri.query["allowInsecure"] == "1" || uri.query["insecure"] == "1") put("insecure", true)
        if (security == "reality") {
            put(
                "reality",
                JSONObject()
                    .put("enabled", true)
                    .put("public_key", uri.query["pbk"].orEmpty())
                    .put("short_id", uri.query["sid"].orEmpty()),
            )
        }
    }

    private fun transportFor(uri: UriParts): JSONObject? =
        if (uri.query["type"] == "ws") {
            JSONObject()
                .put("type", "ws")
                .put("path", uri.query["path"] ?: "/")
                .put("headers", JSONObject().put("Host", uri.query["host"] ?: uri.host))
        } else {
            null
        }
}

package com.freedpi.proxy.data.subscriptions

import android.util.Base64
import java.net.URI
import java.net.URLDecoder
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Turns a subscription body into [ParsedNode]s.
 *
 * Supported formats: base64 of a URI list, a plain URI list, and JSON
 * (sing-box `outbounds`, or an array of objects with a `uri` field).
 *
 * Allowlist: VLESS+Reality, VLESS+WS, VMess+WS, Trojan, Hysteria2, TUIC.
 * Bare WireGuard and OpenVPN are dropped.
 */
object SubscriptionParser {

    private val BANNED_SCHEMES = setOf("wireguard", "wg", "openvpn", "ovpn")

    fun parse(body: String): List<ParsedNode> {
        val trimmed = body.trim().removePrefix("\uFEFF")
        if (trimmed.isEmpty()) return emptyList()

        val text = if (looksLikeJson(trimmed)) trimmed else decodeBase64OrSelf(trimmed)
        return if (looksLikeJson(text)) parseJson(text) else parseUriList(text)
    }

    // ------------------------------------------------------------- url list ---

    private fun parseUriList(text: String): List<ParsedNode> =
        text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && it.contains("://") }
            .mapNotNull { parseUri(it) }
            .distinctBy { it.rawUri }
            .toList()

    fun parseUri(line: String): ParsedNode? {
        val scheme = line.substringBefore("://", "").lowercase()
        if (scheme.isEmpty() || scheme in BANNED_SCHEMES) return null
        if (scheme == "vmess") return parseVmess(line)

        val uri = runCatching { URI(line) }.getOrNull() ?: return null
        val host = uri.host?.lowercase()?.takeIf { isUsableHost(it) } ?: return null
        val port = if (uri.port in 1..65535) uri.port else defaultPort(scheme)
        val query = parseQuery(uri.rawQuery)
        val transport = query["type"]?.lowercase() ?: "tcp"
        val security = query["security"]?.lowercase()

        val protocol = when (scheme) {
            "vless" -> when {
                security == "reality" -> NodeProtocol.VLESS_REALITY
                transport == "ws" -> NodeProtocol.VLESS_WS
                else -> null
            }
            "vmess" -> if (transport == "ws") NodeProtocol.VMESS_WS else null
            "trojan" -> NodeProtocol.TROJAN
            "hysteria2", "hy2" -> NodeProtocol.HYSTERIA2
            "tuic" -> NodeProtocol.TUIC
            else -> null
        } ?: return null

        return ParsedNode(
            protocol = protocol,
            rawUri = line,
            host = host,
            port = port,
            remark = uri.fragment?.takeIf { it.isNotBlank() },
        )
    }

    private fun parseVmess(line: String): ParsedNode? {
        val payload = line.removePrefix("vmess://").substringBefore("#")
        val json = decodeBase64OrSelf(payload)
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val transport = obj.optString("net", "tcp").lowercase()
        if (transport != "ws") return null
        val host = obj.optString("add", "").lowercase().takeIf { isUsableHost(it) } ?: return null
        val port = obj.optInt("port", 0)
        if (port !in 1..65535) return null
        return ParsedNode(NodeProtocol.VMESS_WS, line, host, port, obj.optString("ps", "").ifBlank { null })
    }

    // ------------------------------------------------------------------ json ---

    private fun parseJson(text: String): List<ParsedNode> {
        val root = runCatching { JSONTokener(text).nextValue() }.getOrNull() ?: return emptyList()
        val objects = mutableListOf<JSONObject>()

        fun collect(value: Any?) {
            when (value) {
                is JSONArray -> for (index in 0 until value.length()) collect(value.opt(index))
                is JSONObject -> {
                    val uri = value.optString("uri", "")
                    if (uri.contains("://")) {
                        // Wrapped URI entries are handled by parseUriList later.
                        objects.add(value)
                    } else {
                        val outbounds = value.optJSONArray("outbounds")
                        val nodes = value.optJSONArray("nodes") ?: value.optJSONArray("proxies")
                        when {
                            outbounds != null -> collect(outbounds)
                            nodes != null -> collect(nodes)
                            else -> objects.add(value)
                        }
                    }
                }
            }
        }

        collect(root)
        return objects.mapNotNull(::nodeFromJson).distinctBy { it.rawUri }
    }

    private fun nodeFromJson(obj: JSONObject): ParsedNode? {
        val uri = obj.optString("uri", "")
        if (uri.contains("://")) return parseUri(uri)

        val type = obj.optString("type", obj.optString("protocol", "")).lowercase()
        val server = obj.optString("server", obj.optString("address", obj.optString("add", "")))
        val port = obj.optInt("server_port", obj.optInt("port", 0))
        if (server.isEmpty() || !isUsableHost(server.lowercase()) || port !in 1..65535) return null

        val transport = obj.optJSONObject("transport")
        val transportType = transport?.optString("type", "")?.lowercase().orEmpty()
        val tls = obj.optJSONObject("tls")
        val reality = tls?.optJSONObject("reality") != null

        val protocol = when (type) {
            "vless" -> when {
                reality -> NodeProtocol.VLESS_REALITY
                transportType == "ws" -> NodeProtocol.VLESS_WS
                else -> null
            }
            "vmess" -> if (transportType == "ws") NodeProtocol.VMESS_WS else null
            "trojan" -> NodeProtocol.TROJAN
            "hysteria2", "hy2" -> NodeProtocol.HYSTERIA2
            "tuic" -> NodeProtocol.TUIC
            else -> null
        } ?: return null

        val query = buildList {
            if (transportType.isNotEmpty()) add("type=$transportType")
            if (reality) add("security=reality")
        }.joinToString("&")

        val scheme = when (protocol) {
            NodeProtocol.HYSTERIA2 -> "hysteria2"
            NodeProtocol.TUIC -> "tuic"
            else -> if (type == "vmess") "vmess" else type
        }
        val remark = obj.optString("tag", "").ifBlank { null }
        val rawUri = buildString {
            append(scheme).append("://").append(server).append(':').append(port)
            if (query.isNotEmpty()) append('?').append(query)
            if (remark != null) append('#').append(remark)
        }
        return ParsedNode(protocol, rawUri, server.lowercase(), port, remark)
    }

    // --------------------------------------------------------------- helpers ---

    private fun looksLikeJson(text: String): Boolean {
        val first = text.firstOrNull() ?: return false
        return first == '{' || first == '['
    }

    private fun decodeBase64OrSelf(text: String): String {
        if (text.contains("://")) return text
        val cleaned = text.filterNot { it.isWhitespace() }
        if (cleaned.length < 8) return text
        val decoded = runCatching {
            val normalized = cleaned
                .replace('-', '+')
                .replace('_', '/')
                .let { value -> value + "=".repeat((4 - value.length % 4) % 4) }
            String(Base64.decode(normalized, Base64.DEFAULT), Charsets.UTF_8)
        }.getOrNull() ?: return text
        return decoded.takeIf { it.contains("://") } ?: text
    }

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        return rawQuery.split('&').mapNotNull { pair ->
            val key = pair.substringBefore('=', "")
            if (key.isEmpty()) return@mapNotNull null
            val value = pair.substringAfter('=', "")
            val decoded = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
            key.lowercase() to decoded
        }.toMap()
    }

    private fun defaultPort(scheme: String): Int = when (scheme) {
        "hysteria2", "hy2" -> 443
        "tuic" -> 443
        else -> 443
    }

    private fun isUsableHost(host: String): Boolean {
        if (host.isBlank()) return false
        if (host == "localhost" || host == "0.0.0.0" || host == "::1") return false
        if (host.startsWith("127.")) return false
        if (host.endsWith(".local")) return false
        return true
    }
}

package com.freedpi.proxy.core.libbox

import android.net.Uri
import org.json.JSONObject
import java.util.Base64

/** Scheme, user info, host, port and query of a share link. */
internal class UriParts private constructor(
    val user: String,
    val host: String,
    val port: Int,
    val query: Map<String, String>,
) {
    companion object {
        operator fun invoke(raw: String): UriParts? {
            val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return null
            val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
            val port = if (uri.port > 0) uri.port else 443
            val user = runCatching {
                java.net.URLDecoder.decode(uri.userInfo.orEmpty(), "UTF-8")
            }.getOrDefault(uri.userInfo.orEmpty())
            val query = runCatching {
                buildMap {
                    uri.queryParameterNames.forEach { name ->
                        uri.getQueryParameter(name)?.let { put(name, it) }
                    }
                }
            }.getOrDefault(emptyMap())
            return UriParts(user, host, port, query)
        }
    }
}

/** Fields of a `vmess://` link (base64 JSON). */
internal data class VmessLink(
    val id: String,
    val host: String,
    val port: Int,
    val path: String,
    val wsHost: String,
    val tls: Boolean,
    val sni: String,
) {
    companion object {
        fun parse(raw: String): VmessLink? {
            val payload = raw.removePrefix("vmess://").substringBefore("#").trim()
            if (payload.isEmpty()) return null
            val decoded = runCatching {
                val normalized = payload
                    .replace('-', '+')
                    .replace('_', '/')
                    .let { it + "=".repeat((4 - it.length % 4) % 4) }
                String(Base64.getDecoder().decode(normalized), Charsets.UTF_8)
            }.getOrNull() ?: return null
            val json = runCatching { JSONObject(decoded) }.getOrNull() ?: return null
            val host = json.optString("add")
            val port = json.optInt("port")
            val id = json.optString("id")
            if (host.isBlank() || port !in 1..65535 || id.isBlank()) return null
            return VmessLink(
                id = id,
                host = host,
                port = port,
                path = json.optString("path"),
                wsHost = json.optString("host"),
                tls = json.optString("tls") == "tls",
                sni = json.optString("sni"),
            )
        }
    }
}

package com.freedpi.proxy.service.dns

import java.net.URI
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Blocking DNS-over-HTTPS client (RFC 8484, POST with a binary body).
 *
 * The custom endpoint comes first, then the built-in presets as a fallback.
 * Call it from a background dispatcher only.
 */
class DohResolver(
    endpoint: String,
    extraEndpoints: List<String> = DohServers.presets,
    private val client: OkHttpClient = defaultClient(),
) {

    private val endpoints: List<String> = buildList {
        if (DohServers.isUsable(endpoint)) add(endpoint.trim())
        extraEndpoints.filter(DohServers::isUsable).forEach { url ->
            if (!contains(url)) add(url)
        }
    }.ifEmpty { listOf(DohServers.CLOUDFLARE) }

    /** Host of the first endpoint, for the state detail line. */
    val hostLabel: String =
        runCatching { URI(endpoints.first()).host }.getOrNull() ?: "DoH"

    /** Returns the raw DNS answer for [query], or null when every endpoint failed. */
    fun resolve(query: ByteArray): ByteArray? {
        for (endpoint in endpoints) {
            val answer = ask(endpoint, query) ?: continue
            if (isValidAnswer(query, answer)) return answer
        }
        return null
    }

    private fun ask(endpoint: String, query: ByteArray): ByteArray? = runCatching {
        val request = Request.Builder()
            .url(endpoint)
            .header("Accept", DNS_MEDIA_TYPE.toString())
            .post(query.toRequestBody(DNS_MEDIA_TYPE))
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                null
            } else {
                response.body?.bytes()?.takeIf { it.size >= DNS_HEADER_SIZE }
            }
        }
    }.getOrNull()

    /** The answer must repeat the query id and have the response bit set. */
    private fun isValidAnswer(query: ByteArray, answer: ByteArray): Boolean {
        if (query.size < DNS_HEADER_SIZE || answer.size < DNS_HEADER_SIZE) return false
        if (query[0] != answer[0] || query[1] != answer[1]) return false
        return (answer[2].toInt() and 0x80) != 0
    }

    private companion object {
        val DNS_MEDIA_TYPE = "application/dns-message".toMediaType()
        const val DNS_HEADER_SIZE = 12

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}

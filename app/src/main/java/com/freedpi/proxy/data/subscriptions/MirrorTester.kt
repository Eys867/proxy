package com.freedpi.proxy.data.subscriptions

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Downloads one mirror URL and checks whether its body is a real subscription.
 * Used by the subscription screen, so a mirror can be tested before it is saved.
 */
class MirrorTester(
    private val http: OkHttpClient = defaultClient(),
    private val minValidNodes: Int = SubscriptionManager.MIN_VALID_NODES,
) {

    data class Probe(
        val url: String,
        val ok: Boolean,
        val nodes: Int,
        val latencyMs: Int,
        val message: String?,
    )

    /** Tests every URL at the same time and keeps the input order. */
    suspend fun testAll(urls: List<String>): List<Probe> = coroutineScope {
        urls.distinct().map { url ->
            async(Dispatchers.IO) { test(url) }
        }.awaitAll()
    }

    suspend fun test(url: String): Probe = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        runCatching {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", SubscriptionManager.USER_AGENT)
                .header("Accept", "text/plain, application/json, */*")
                .header("Cache-Control", "no-cache")
                .build()
            http.newCall(request).execute().use { response ->
                val latency = (System.currentTimeMillis() - started).toInt()
                if (!response.isSuccessful) {
                    return@use Probe(url, false, 0, latency, "HTTP ${response.code}")
                }
                val body = response.body?.string().orEmpty()
                when (val validation = ResponseValidator.validate(body, minValidNodes)) {
                    is ResponseValidator.Validation.Ok ->
                        Probe(url, true, validation.nodes.size, latency, null)

                    is ResponseValidator.Validation.Rejected ->
                        Probe(url, false, 0, latency, validation.reason)
                }
            }
        }.getOrElse { error ->
            Probe(
                url = url,
                ok = false,
                nodes = 0,
                latencyMs = (System.currentTimeMillis() - started).toInt(),
                message = error.message ?: error.javaClass.simpleName,
            )
        }
    }

    private companion object {
        fun defaultClient(): OkHttpClient {
            val timeout = 5_000L
            return OkHttpClient.Builder()
                .connectTimeout(timeout, TimeUnit.MILLISECONDS)
                .readTimeout(timeout, TimeUnit.MILLISECONDS)
                .callTimeout(timeout * 2, TimeUnit.MILLISECONDS)
                .followRedirects(true)
                .build()
        }
    }
}

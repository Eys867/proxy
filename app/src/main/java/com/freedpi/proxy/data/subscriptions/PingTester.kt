package com.freedpi.proxy.data.subscriptions

import com.freedpi.proxy.data.db.ProxyNodeEntity
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Parallel latency test for the top N nodes.
 *
 * Node latency is the TCP connect time to `host:port` - a real measure that
 * needs no working tunnel. Before the test, an HTTP GET to
 * `generate_204` checks that the device has network at all; if it fails, all
 * cached latencies are kept and nothing is marked dead.
 */
class PingTester(
    private val generate204Url: String = "https://www.gstatic.com/generate_204",
    private val connectTimeoutMs: Int = 1500,
    private val parallelism: Int = 8,
) {

    data class PingResult(
        val nodeId: String,
        val latencyMs: Int?,
        val alive: Boolean,
    )

    suspend fun ping(nodes: List<ProxyNodeEntity>, http: OkHttpClient): List<PingResult> {
        if (nodes.isEmpty()) return emptyList()

        val hasNetwork = withContext(Dispatchers.IO) { probeGenerate204(http) }
        if (!hasNetwork) {
            return nodes.map { PingResult(it.id, it.lastLatencyMs, it.alive) }
        }

        return coroutineScope {
            val permits = Semaphore(parallelism)
            nodes.map { node ->
                async(Dispatchers.IO) {
                    permits.withPermit { probeTcp(node) }
                }
            }.awaitAll()
        }
    }

    private fun probeTcp(node: ProxyNodeEntity): PingResult {
        val started = System.nanoTime()
        val alive = runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(node.host, node.port), connectTimeoutMs)
            }
        }.isSuccess
        val latency = ((System.nanoTime() - started) / 1_000_000L).toInt()
        return PingResult(
            nodeId = node.id,
            latencyMs = if (alive) latency else null,
            alive = alive,
        )
    }

    private fun probeGenerate204(http: OkHttpClient): Boolean = runCatching {
        val request = Request.Builder().url(generate204Url).get().build()
        http.newCall(request).execute().use { response ->
            response.code == 204 || response.isSuccessful
        }
    }.getOrDefault(false)
}

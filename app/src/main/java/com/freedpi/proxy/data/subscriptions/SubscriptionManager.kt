package com.freedpi.proxy.data.subscriptions

import com.freedpi.proxy.data.db.MirrorMetricDao
import com.freedpi.proxy.data.db.MirrorMetricEntity
import com.freedpi.proxy.data.db.ProxyNodeDao
import com.freedpi.proxy.data.db.ProxyNodeEntity
import com.freedpi.proxy.data.db.SubscriptionSourceDao
import com.freedpi.proxy.data.db.SubscriptionSourceEntity
import java.io.IOException
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray

/**
 * Downloads subscriptions with mirror failover, keeps metrics, cache and
 * latencies in Room.
 *
 * The first URL in [SubscriptionSourceEntity.mirrorsJson] is the primary URL:
 * conditional headers (ETag / Last-Modified) and the CDN rewrite apply to it.
 * Further entries are custom mirrors and may contain the `{url}` placeholder.
 */
class SubscriptionManager(
    private val sourceDao: SubscriptionSourceDao,
    private val mirrorDao: MirrorMetricDao,
    private val nodeDao: ProxyNodeDao,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val pingTester: PingTester = PingTester(),
    private val minValidNodes: Int = MIN_VALID_NODES,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    private val _lastBestNode = MutableStateFlow<ProxyNodeEntity?>(null)

    /** Node with the lowest measured latency from the last refresh. */
    val lastBestNode: StateFlow<ProxyNodeEntity?> = _lastBestNode.asStateFlow()

    // ------------------------------------------------------------- public api ---

    fun observeSources(): Flow<List<SubscriptionSourceEntity>> = sourceDao.observeAll()

    fun observeNodes(sourceId: String): Flow<List<ProxyNodeEntity>> = nodeDao.observeBySource(sourceId)

    suspend fun bestNode(): ProxyNodeEntity? = nodeDao.getBest(1).firstOrNull()

    /** Creates or updates a source. [mirrors] first entry is the primary URL. */
    suspend fun saveSource(
        id: String,
        name: String,
        mirrors: List<String>,
        raceEnabled: Boolean = true,
    ) {
        val existing = sourceDao.getById(id)
        sourceDao.upsert(
            SubscriptionSourceEntity(
                id = id,
                name = name,
                mirrorsJson = JSONArray(mirrors).toString(),
                etag = existing?.etag,
                lastModified = existing?.lastModified,
                lastSync = existing?.lastSync,
                raceEnabled = raceEnabled,
            )
        )
    }

    suspend fun refreshAll(): List<MirrorFetchResult> =
        sourceDao.getAll().map { source -> refresh(source.id) }

    /**
     * Refreshes one source: failover over mirrors, validation, cache fallback,
     * then a parallel latency test for the top nodes.
     */
    suspend fun refresh(sourceId: String): MirrorFetchResult = withContext(Dispatchers.IO) {
        val source = sourceDao.getById(sourceId)
            ?: return@withContext cacheResult(sourceId, "source not found")

        val primaryUrl = parseMirrorList(source.mirrorsJson).firstOrNull()
            ?: return@withContext cacheResult(sourceId, "no mirror configured")

        val candidates = MirrorChain.build(primaryUrl, parseMirrorList(source.mirrorsJson))
        if (candidates.isEmpty()) {
            return@withContext cacheResult(sourceId, "no usable mirror url")
        }

        val now = clock()
        val metrics = mirrorDao.getForSource(sourceId).associateBy { it.mirrorUrl }
        val coolingDown = candidates.filter { (metrics[it.url]?.cooldownUntil ?: 0L) <= now }
        val pool = if (coolingDown.isNotEmpty()) {
            coolingDown
        } else {
            // Every mirror is cooling down: try the one that recovers first.
            candidates
                .minByOrNull { metrics[it.url]?.cooldownUntil ?: Long.MAX_VALUE }
                ?.let { listOf(it) }
                .orEmpty()
        }
        if (pool.isEmpty()) return@withContext cacheResult(sourceId, "no mirror available")

        val failed = mutableListOf<FetchOutcome>()
        val success = if (source.raceEnabled && pool.size >= RACE_WIDTH) {
            val race = race(pool.take(RACE_WIDTH), source, now)
            failed += race.failed
            race.best
        } else {
            fetchSequential(pool, source, now, failed)
        }

        if (success == null) {
            val summary = failed
                .map { "${hostOf(it.candidate.url)}: ${it.failure ?: "failed"}" }
                .joinToString("; ")
                .take(MAX_ERROR_LENGTH)
                .ifBlank { "all mirrors failed" }
            return@withContext cacheResult(sourceId, summary)
        }

        if (success.notModified) {
            sourceDao.updateSyncState(sourceId, source.etag, source.lastModified, now)
            return@withContext MirrorFetchResult(
                sourceId = sourceId,
                usedMirror = success.candidate.url,
                sourceTag = MirrorTag.CACHE,
                nodes = nodeDao.getBySource(sourceId),
                fromCache = true,
                isStale = false,
                errorSummary = null,
            )
        }

        saveNodes(sourceId, success.nodes, now)
        sourceDao.updateSyncState(
            id = sourceId,
            etag = success.etag ?: source.etag,
            lastModified = success.lastModified ?: source.lastModified,
            lastSync = now,
        )
        pingAndSelect(sourceId, now)

        MirrorFetchResult(
            sourceId = sourceId,
            usedMirror = success.candidate.url,
            sourceTag = success.candidate.tag,
            nodes = nodeDao.getBySource(sourceId),
            fromCache = false,
            isStale = false,
            errorSummary = null,
        )
    }

    // --------------------------------------------------------------- failover ---

    private suspend fun fetchSequential(
        pool: List<MirrorCandidate>,
        source: SubscriptionSourceEntity,
        now: Long,
        failed: MutableList<FetchOutcome>,
    ): FetchOutcome? {
        for (candidate in pool) {
            val outcome = fetchOne(candidate, source, now)
            if (outcome.isUsable) return outcome
            failed += outcome
        }
        return null
    }

    /** Queries the top mirrors at the same time and keeps the first valid answer. */
    private suspend fun race(
        candidates: List<MirrorCandidate>,
        source: SubscriptionSourceEntity,
        now: Long,
    ): RaceOutcome = coroutineScope {
        val channel = Channel<FetchOutcome>(candidates.size)
        val jobs = candidates.map { candidate ->
            launch { channel.send(fetchOne(candidate, source, now)) }
        }
        val failed = mutableListOf<FetchOutcome>()
        try {
            repeat(candidates.size) {
                val outcome = channel.receive()
                if (outcome.isUsable) return@coroutineScope RaceOutcome(outcome, failed)
                failed += outcome
            }
            RaceOutcome(null, failed)
        } finally {
            channel.close()
            jobs.forEach { it.cancel() }
        }
    }

    private suspend fun fetchOne(
        candidate: MirrorCandidate,
        source: SubscriptionSourceEntity,
        now: Long,
    ): FetchOutcome {
        val builder = Request.Builder()
            .url(candidate.url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/plain, application/json, */*")
            .header("Cache-Control", "no-cache")
        if (candidate.isPrimary) {
            source.etag?.let { builder.header("If-None-Match", it) }
            source.lastModified?.let { builder.header("If-Modified-Since", it) }
        }

        val started = clock()
        return try {
            httpClient.newCall(builder.build()).execute().use { response ->
                val latency = (clock() - started).toInt().coerceAtLeast(0)
                when {
                    response.code == HTTP_NOT_MODIFIED -> {
                        recordSuccess(source.id, candidate.url, latency, now)
                        FetchOutcome(candidate, latency, notModified = true)
                    }

                    !response.isSuccessful -> {
                        recordFailure(source.id, candidate.url, now)
                        FetchOutcome(candidate, latency, failure = "HTTP ${response.code}")
                    }

                    else -> {
                        val body = response.body?.string().orEmpty()
                        when (val validation = ResponseValidator.validate(body, minValidNodes)) {
                            is ResponseValidator.Validation.Ok -> {
                                recordSuccess(source.id, candidate.url, latency, now)
                                FetchOutcome(
                                    candidate = candidate,
                                    latencyMs = latency,
                                    nodes = validation.nodes,
                                    etag = response.header("ETag"),
                                    lastModified = response.header("Last-Modified"),
                                )
                            }

                            is ResponseValidator.Validation.Rejected -> {
                                recordFailure(source.id, candidate.url, now)
                                FetchOutcome(candidate, latency, failure = validation.reason)
                            }
                        }
                    }
                }
            }
        } catch (e: IOException) {
            val latency = (clock() - started).toInt().coerceAtLeast(0)
            recordFailure(source.id, candidate.url, now)
            FetchOutcome(
                candidate = candidate,
                latencyMs = latency,
                failure = "${e.javaClass.simpleName}: ${e.message ?: "request failed"}",
            )
        }
    }

    // ---------------------------------------------------------------- storage ---

    private suspend fun saveNodes(sourceId: String, nodes: List<ParsedNode>, now: Long) {
        val entities = nodes.map { node ->
            ProxyNodeEntity(
                id = nodeId(sourceId, node.rawUri),
                sourceId = sourceId,
                protocol = node.protocol.wireName,
                rawUri = node.rawUri,
                host = node.host,
                port = node.port,
                lastLatencyMs = null,
                alive = false,
                updatedAt = now,
            )
        }.distinctBy { it.id }
        nodeDao.replaceAll(sourceId, entities)
    }

    /** Pings the top nodes by last known latency, in parallel, and keeps the best. */
    private suspend fun pingAndSelect(sourceId: String, now: Long) {
        val nodes = nodeDao.getBySource(sourceId)
        if (nodes.isEmpty()) {
            _lastBestNode.value = null
            return
        }

        val candidates = nodes
            .sortedBy { it.lastLatencyMs ?: Int.MAX_VALUE }
            .take(TOP_NODES_TO_PING)
        val results = pingTester.ping(candidates, httpClient)
        val byId = candidates.associateBy { it.id }

        val updated = results.mapNotNull { result ->
            val node = byId[result.nodeId] ?: return@mapNotNull null
            node.copy(
                lastLatencyMs = result.latencyMs,
                alive = result.alive,
                updatedAt = now,
            )
        }
        if (updated.isNotEmpty()) nodeDao.updateAll(updated)

        _lastBestNode.value = nodeDao.getBySource(sourceId)
            .filter { it.alive && it.lastLatencyMs != null }
            .minByOrNull { it.lastLatencyMs ?: Int.MAX_VALUE }
    }

    private suspend fun cacheResult(sourceId: String, error: String): MirrorFetchResult =
        MirrorFetchResult(
            sourceId = sourceId,
            usedMirror = null,
            sourceTag = MirrorTag.CACHE,
            nodes = nodeDao.getBySource(sourceId),
            fromCache = true,
            isStale = true,
            errorSummary = error,
        )

    // ---------------------------------------------------------------- metrics ---

    private suspend fun recordSuccess(sourceId: String, mirrorUrl: String, latencyMs: Int, now: Long) {
        val current = mirrorDao.get(sourceId, mirrorUrl)
        val average = current?.avgLatencyMs?.let { (it * 3 + latencyMs) / 4 } ?: latencyMs
        mirrorDao.upsert(
            MirrorMetricEntity(
                sourceId = sourceId,
                mirrorUrl = mirrorUrl,
                lastSuccessAt = now,
                avgLatencyMs = average,
                failCount = 0,
                cooldownUntil = null,
            )
        )
    }

    private suspend fun recordFailure(sourceId: String, mirrorUrl: String, now: Long) {
        val current = mirrorDao.get(sourceId, mirrorUrl)
        val failCount = (current?.failCount ?: 0) + 1
        val cooldownUntil = if (failCount >= FAIL_THRESHOLD) {
            now + COOLDOWN_MS
        } else {
            current?.cooldownUntil
        }
        mirrorDao.upsert(
            MirrorMetricEntity(
                sourceId = sourceId,
                mirrorUrl = mirrorUrl,
                lastSuccessAt = current?.lastSuccessAt,
                avgLatencyMs = current?.avgLatencyMs,
                failCount = failCount,
                cooldownUntil = cooldownUntil,
            )
        )
    }

    // ---------------------------------------------------------------- helpers ---

    private data class FetchOutcome(
        val candidate: MirrorCandidate,
        val latencyMs: Int,
        val notModified: Boolean = false,
        val nodes: List<ParsedNode> = emptyList(),
        val etag: String? = null,
        val lastModified: String? = null,
        val failure: String? = null,
    ) {
        val isUsable: Boolean
            get() = notModified || (failure == null && nodes.isNotEmpty())
    }

    private data class RaceOutcome(
        val best: FetchOutcome?,
        val failed: List<FetchOutcome>,
    )

    private fun parseMirrorList(mirrorsJson: String): List<String> = runCatching {
        val array = JSONArray(mirrorsJson)
        (0 until array.length()).mapNotNull { index ->
            array.optString(index, "").takeIf { it.isNotBlank() }
        }
    }.getOrDefault(emptyList())

    private fun hostOf(url: String): String =
        runCatching { URI(url).host }.getOrNull() ?: url

    private fun nodeId(sourceId: String, rawUri: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$sourceId|$rawUri".toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    companion object {
        /** A body with fewer nodes than this is treated as broken. */
        const val MIN_VALID_NODES = 3

        /** Mirror rest time after [FAIL_THRESHOLD] errors in a row. */
        const val COOLDOWN_MS = 30L * 60L * 1000L

        /** Errors in a row that trigger the cooldown. */
        const val FAIL_THRESHOLD = 2

        /** How many nodes go to the latency test. */
        const val TOP_NODES_TO_PING = 20

        /** How many mirrors are queried at the same time in race mode. */
        const val RACE_WIDTH = 2

        const val USER_AGENT = "FreeDpi/0.1 (+android)"

        private const val HTTP_NOT_MODIFIED = 304
        private const val MAX_ERROR_LENGTH = 600
    }
}

/** Per-request timeout: 3-5 s by requirement, 4 s by default. */
private const val REQUEST_TIMEOUT_MS = 4_000L

private fun defaultHttpClient(): OkHttpClient {
    val timeout = REQUEST_TIMEOUT_MS.coerceIn(3_000L, 5_000L)
    return OkHttpClient.Builder()
        .connectTimeout(timeout, TimeUnit.MILLISECONDS)
        .readTimeout(timeout, TimeUnit.MILLISECONDS)
        .writeTimeout(timeout, TimeUnit.MILLISECONDS)
        .callTimeout(timeout * 2, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .build()
}

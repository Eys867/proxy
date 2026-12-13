package com.freedpi.proxy.data.db

import androidx.room.Entity

/**
 * Health of one mirror of one source. Key = (sourceId, mirrorUrl).
 *
 * [cooldownUntil] is an epoch-ms timestamp; the mirror is skipped until then.
 * [avgLatencyMs] is an exponential moving average of successful fetch times.
 */
@Entity(
    tableName = "mirror_metrics",
    primaryKeys = ["sourceId", "mirrorUrl"],
)
data class MirrorMetricEntity(
    val sourceId: String,
    val mirrorUrl: String,
    val lastSuccessAt: Long? = null,
    val avgLatencyMs: Int? = null,
    val failCount: Int = 0,
    val cooldownUntil: Long? = null,
)

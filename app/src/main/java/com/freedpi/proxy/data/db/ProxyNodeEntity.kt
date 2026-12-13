package com.freedpi.proxy.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One parsed proxy node. [rawUri] keeps the original URI so the tunnel engine
 * can build a config later. [id] is a stable hash of (sourceId, rawUri).
 */
@Entity(
    tableName = "proxy_nodes",
    indices = [Index("sourceId"), Index("alive", "lastLatencyMs")],
    foreignKeys = [
        ForeignKey(
            entity = SubscriptionSourceEntity::class,
            parentColumns = ["id"],
            childColumns = ["sourceId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ProxyNodeEntity(
    @PrimaryKey val id: String,
    val sourceId: String,
    val protocol: String,
    val rawUri: String,
    val host: String,
    val port: Int,
    val lastLatencyMs: Int? = null,
    val alive: Boolean = false,
    val updatedAt: Long = 0L,
)

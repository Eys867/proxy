package com.freedpi.proxy.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A subscription source.
 *
 * [mirrorsJson] is a JSON array of strings. Its first entry is the primary URL
 * (the "canonical" link). Other entries are custom mirrors; an entry may use
 * the `{url}` placeholder, e.g. `https://my-proxy/raw?u={url}`.
 */
@Entity(tableName = "subscription_sources")
data class SubscriptionSourceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val mirrorsJson: String = "[]",
    val etag: String? = null,
    val lastModified: String? = null,
    val lastSync: Long? = null,
    val raceEnabled: Boolean = true,
)

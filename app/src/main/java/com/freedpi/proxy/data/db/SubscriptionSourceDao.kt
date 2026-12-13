package com.freedpi.proxy.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface SubscriptionSourceDao {

    @Query("SELECT * FROM subscription_sources ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<SubscriptionSourceEntity>>

    @Query("SELECT * FROM subscription_sources ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAll(): List<SubscriptionSourceEntity>

    @Query("SELECT * FROM subscription_sources WHERE id = :id")
    suspend fun getById(id: String): SubscriptionSourceEntity?

    @Upsert
    suspend fun upsert(source: SubscriptionSourceEntity)

    @Query(
        "UPDATE subscription_sources " +
            "SET etag = :etag, lastModified = :lastModified, lastSync = :lastSync " +
            "WHERE id = :id"
    )
    suspend fun updateSyncState(id: String, etag: String?, lastModified: String?, lastSync: Long)

    @Query("UPDATE subscription_sources SET raceEnabled = :enabled WHERE id = :id")
    suspend fun setRaceEnabled(id: String, enabled: Boolean)

    @Query("DELETE FROM subscription_sources WHERE id = :id")
    suspend fun delete(id: String)
}

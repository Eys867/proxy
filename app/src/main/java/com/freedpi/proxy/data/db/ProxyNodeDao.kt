package com.freedpi.proxy.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ProxyNodeDao {

    @Query("SELECT * FROM proxy_nodes WHERE sourceId = :sourceId ORDER BY updatedAt DESC")
    suspend fun getBySource(sourceId: String): List<ProxyNodeEntity>

    @Query("SELECT * FROM proxy_nodes WHERE sourceId = :sourceId ORDER BY updatedAt DESC")
    fun observeBySource(sourceId: String): Flow<List<ProxyNodeEntity>>

    @Query(
        "SELECT * FROM proxy_nodes WHERE alive = 1 " +
            "ORDER BY lastLatencyMs IS NULL, lastLatencyMs ASC LIMIT :limit"
    )
    suspend fun getBest(limit: Int): List<ProxyNodeEntity>

    @Query("SELECT * FROM proxy_nodes WHERE alive = 1 ORDER BY lastLatencyMs IS NULL, lastLatencyMs ASC")
    fun observeAlive(): Flow<List<ProxyNodeEntity>>

    /** Any stored node, alive or not: used when the ping marked everything dead. */
    @Query("SELECT * FROM proxy_nodes ORDER BY lastLatencyMs IS NULL, lastLatencyMs ASC LIMIT :limit")
    suspend fun getAny(limit: Int): List<ProxyNodeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(nodes: List<ProxyNodeEntity>)

    @Update
    suspend fun updateAll(nodes: List<ProxyNodeEntity>)

    @Query("DELETE FROM proxy_nodes WHERE sourceId = :sourceId")
    suspend fun deleteBySource(sourceId: String)

    @Query("DELETE FROM proxy_nodes")
    suspend fun deleteAll()

    /** Replaces the node list of one source in a single transaction. */
    @Transaction
    suspend fun replaceAll(sourceId: String, nodes: List<ProxyNodeEntity>) {
        deleteBySource(sourceId)
        insertAll(nodes)
    }
}

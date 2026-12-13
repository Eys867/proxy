package com.freedpi.proxy.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert

@Dao
interface MirrorMetricDao {

    @Query("SELECT * FROM mirror_metrics WHERE sourceId = :sourceId")
    suspend fun getForSource(sourceId: String): List<MirrorMetricEntity>

    @Query("SELECT * FROM mirror_metrics WHERE sourceId = :sourceId AND mirrorUrl = :mirrorUrl")
    suspend fun get(sourceId: String, mirrorUrl: String): MirrorMetricEntity?

    @Upsert
    suspend fun upsert(metric: MirrorMetricEntity)

    @Query("DELETE FROM mirror_metrics WHERE sourceId = :sourceId")
    suspend fun deleteForSource(sourceId: String)
}

package com.sleepalfa.sleepalfa.data.cache

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface InsightDao {

    @Query("SELECT * FROM cached_insights WHERE date = :date LIMIT 1")
    suspend fun getByDate(date: String): CachedInsight?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(insight: CachedInsight)

    @Query("DELETE FROM cached_insights WHERE cachedAt < :cutoffMs")
    suspend fun deleteOlderThan(cutoffMs: Long)

    @Query("DELETE FROM cached_insights")
    suspend fun deleteAll()
}

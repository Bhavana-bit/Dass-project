package com.sleepalfa.sleepalfa.data.cache

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface SleepScoreDao {

    @Query(
        "SELECT * FROM cached_sleep_scores " +
        "WHERE date >= :startDate AND date <= :endDate " +
        "ORDER BY date ASC"
    )
    suspend fun getByDateRange(startDate: String, endDate: String): List<CachedSleepScore>

    @Query("SELECT * FROM cached_sleep_scores WHERE date = :date LIMIT 1")
    suspend fun getByDate(date: String): CachedSleepScore?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(scores: List<CachedSleepScore>)

    @Query("DELETE FROM cached_sleep_scores WHERE cachedAt < :cutoffMs")
    suspend fun deleteOlderThan(cutoffMs: Long)

    @Query("DELETE FROM cached_sleep_scores WHERE date >= :startDate AND date <= :endDate")
    suspend fun deleteByDateRange(startDate: String, endDate: String)
}

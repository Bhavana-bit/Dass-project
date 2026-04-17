package com.sleepalfa.sleepalfa.data.cache

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface HealthRecordDao {

    @Query(
        "SELECT * FROM cached_health_records " +
        "WHERE metricType = :metricType AND collectionDate >= :startDate AND collectionDate <= :endDate " +
        "ORDER BY collectionDate DESC, collectionTime DESC"
    )
    suspend fun getByDateRange(metricType: String, startDate: String, endDate: String): List<CachedHealthRecord>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(records: List<CachedHealthRecord>)

    @Query(
        "DELETE FROM cached_health_records WHERE cachedAt < :cutoffMs"
    )
    suspend fun deleteOlderThan(cutoffMs: Long)

    @Query(
        "DELETE FROM cached_health_records " +
        "WHERE metricType = :metricType AND collectionDate >= :startDate AND collectionDate <= :endDate"
    )
    suspend fun deleteByMetricTypeAndDateRange(metricType: String, startDate: String, endDate: String)

    @Query(
        "DELETE FROM cached_health_records " +
        "WHERE collectionDate >= :startDate AND collectionDate <= :endDate"
    )
    suspend fun deleteByDateRange(startDate: String, endDate: String)

    @Query(
        "SELECT MIN(cachedAt) FROM cached_health_records " +
        "WHERE metricType = :metricType AND collectionDate >= :startDate AND collectionDate <= :endDate"
    )
    suspend fun getOldestCacheTime(metricType: String, startDate: String, endDate: String): Long?
}

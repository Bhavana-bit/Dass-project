package com.sleepalfa.sleepalfa.data.cache

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "cached_health_records",
    indices = [
        Index(value = ["metricType", "collectionDate"])
    ]
)
data class CachedHealthRecord(
    @PrimaryKey
    val id: String,
    val metricType: String,
    val collectionDate: String,
    val collectionTime: String,
    val jsonData: String,
    val cachedAt: Long
)

package com.sleepalfa.sleepalfa.data.cache

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "cached_insights")
data class CachedInsight(
    @PrimaryKey
    val date: String,
    val jsonData: String,
    val cachedAt: Long
)

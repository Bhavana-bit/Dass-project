package com.sleepalfa.sleepalfa.data.cache

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "cached_sleep_scores")
data class CachedSleepScore(
    @PrimaryKey
    val date: String,
    val score: Int,
    val grade: String,
    val cachedAt: Long
)

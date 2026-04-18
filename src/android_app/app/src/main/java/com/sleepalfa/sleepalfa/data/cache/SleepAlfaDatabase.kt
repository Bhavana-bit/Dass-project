package com.sleepalfa.sleepalfa.data.cache

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [CachedHealthRecord::class, CachedSleepScore::class],
    version = 2,
    exportSchema = false
)
abstract class SleepAlfaDatabase : RoomDatabase() {

    abstract fun healthRecordDao(): HealthRecordDao
    abstract fun sleepScoreDao(): SleepScoreDao

    companion object {
        @Volatile
        private var INSTANCE: SleepAlfaDatabase? = null

        fun getInstance(context: Context): SleepAlfaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SleepAlfaDatabase::class.java,
                    "sleepalfa_cache.db"
                ).fallbackToDestructiveMigration()
                .build().also { INSTANCE = it }
            }
        }
    }
}

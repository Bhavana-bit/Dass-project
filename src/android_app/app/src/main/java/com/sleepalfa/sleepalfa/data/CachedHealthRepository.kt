package com.sleepalfa.sleepalfa.data

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.sleepalfa.sleepalfa.BuildConfig
import com.sleepalfa.sleepalfa.api.SleepAlfaApiClient
import com.sleepalfa.sleepalfa.data.cache.CachedHealthRecord
import com.sleepalfa.sleepalfa.data.cache.CachedInsight
import com.sleepalfa.sleepalfa.data.cache.CachedSleepScore
import com.sleepalfa.sleepalfa.data.cache.SleepAlfaDatabase
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.CancellationException

object CachedHealthRepository {

    private const val TAG = "CachedHealthRepo"

    /** Health records considered stale after 1 hour. */
    private const val HEALTH_RECORD_TTL_MS = 60 * 60 * 1000L

    /** Sleep scores considered stale after 6 hours. */
    private const val SLEEP_SCORE_TTL_MS = 6 * 60 * 60 * 1000L

    /** Evict cache entries older than 30 days. */
    private const val EVICTION_DAYS = 30

    private val gson = Gson()
    private val mapType = object : TypeToken<Map<String, Any?>>() {}.type

    private lateinit var db: SleepAlfaDatabase

    /**
     * Tracks which (metricType, startDate, endDate) ranges have been fetched
     * in this session, so we never serve partial cached data as a full cache hit.
     * Key = "METRIC|startDate|endDate", Value = fetchedAt timestamp.
     */
    private val fetchedRanges = mutableMapOf<String, Long>()

    fun init(context: Context) {
        db = SleepAlfaDatabase.getInstance(context)
    }

    private fun rangeKey(metricType: String, startDate: String, endDate: String) =
        "$metricType|$startDate|$endDate"

    // ── Health record methods ───────────────────────────────────

    suspend fun getSleepRecordsForDateRange(
        startDate: String,
        endDate: String,
        forceRefresh: Boolean = false
    ): List<Map<String, Any?>> {
        if (!forceRefresh) {
            val cached = getCachedHealthRecords("SLEEP", startDate, endDate)
            if (cached != null) return cached
        }
        val remote = FirestoreHealthRepository.getSleepRecordsForDateRange(startDate, endDate)
        saveHealthRecords("SLEEP", remote)
        fetchedRanges[rangeKey("SLEEP", startDate, endDate)] = System.currentTimeMillis()
        return remote
    }

    suspend fun getHealthRecordsForDateRange(
        metricType: String,
        startDate: String,
        endDate: String,
        forceRefresh: Boolean = false
    ): List<Map<String, Any?>> {
        if (!forceRefresh) {
            val cached = getCachedHealthRecords(metricType, startDate, endDate)
            if (cached != null) return cached
        }
        val remote = FirestoreHealthRepository.getHealthRecordsForDateRange(metricType, startDate, endDate)
        saveHealthRecords(metricType, remote)
        fetchedRanges[rangeKey(metricType, startDate, endDate)] = System.currentTimeMillis()
        return remote
    }

    suspend fun getDailyMetricValues(
        metricType: String,
        days: Int,
        forceRefresh: Boolean = false
    ): List<Pair<String, Map<String, Any?>>> {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = Calendar.getInstance()
        val endDate = fmt.format(cal.time)
        cal.add(Calendar.DAY_OF_MONTH, -(days - 1))
        val startDate = fmt.format(cal.time)

        val records = getHealthRecordsForDateRange(metricType, startDate, endDate, forceRefresh)
        return records
            .groupBy {
                it["collectionDate"] as? String
                    ?: it["startDate"] as? String
                    ?: (it["collectionTime"] as? String)?.take(10)
                    ?: (it["startTime"] as? String)?.take(10)
                    ?: ""
            }
            .filter { it.key.isNotEmpty() }
            .map { (date, recs) -> date to recs.first() }
            .sortedBy { it.first }
    }

    suspend fun getRecentSleepRecords(
        windowHours: Int = 24,
        forceRefresh: Boolean = false
    ): List<Map<String, Any?>> {
        // Use date-based caching: cover enough days for the requested window
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = Calendar.getInstance()
        val endDate = fmt.format(cal.time)
        val daysBack = (windowHours / 24).coerceAtLeast(1)
        cal.add(Calendar.DAY_OF_MONTH, -daysBack)
        val startDate = fmt.format(cal.time)

        if (!forceRefresh) {
            val cached = getCachedHealthRecords("SLEEP", startDate, endDate)
            if (cached != null) {
                // Apply same dedup + window filtering as FirestoreHealthRepository
                return filterRecentSleep(cached, windowHours)
            }
        }
        // Fall back to the original method which has its own dedup logic
        val remote = FirestoreHealthRepository.getRecentSleepRecords(windowHours)
        saveHealthRecords("SLEEP", remote)
        return remote
    }

    suspend fun getCachedSleepScores(
        startDate: String,
        endDate: String,
        forceRefresh: Boolean = false
    ): Map<String, Pair<Int, String>> {
        if (!forceRefresh) {
            val cached = getCachedScores(startDate, endDate)
            if (cached != null) return cached
        }
        val remote = FirestoreHealthRepository.getCachedSleepScores(startDate, endDate)
        saveSleepScores(remote)
        return remote
    }

    // ── Sleep score API methods ─────────────────────────────────

    suspend fun getSleepScore(date: String): Pair<Int, String>? {
        val dao = db.sleepScoreDao()
        val cached = dao.getByDate(date)
        if (cached != null && !isStale(cached.cachedAt, SLEEP_SCORE_TTL_MS)) {
            Log.d(TAG, "Sleep score cache hit: $date")
            return cached.score to cached.grade
        }

        // Try Firestore sleepScores collection first (reliable)
        try {
            val firestoreScores = FirestoreHealthRepository.getCachedSleepScores(date, date)
            val fsResult = firestoreScores[date]
            if (fsResult != null && fsResult.first > 0) {
                dao.insertAll(listOf(CachedSleepScore(date, fsResult.first, fsResult.second, System.currentTimeMillis())))
                Log.d(TAG, "Sleep score from Firestore: $date = ${fsResult.first}")
                return fsResult
            }
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { Log.w(TAG, "Firestore sleep score lookup failed for $date", e) }

        // Fall back to backend API
        val result = SleepAlfaApiClient(BuildConfig.BACKEND_URL).getSleepScore(date) ?: return null
        dao.insertAll(listOf(CachedSleepScore(date, result.first, result.second, System.currentTimeMillis())))
        Log.d(TAG, "Sleep score fetched & cached: $date")
        return result
    }

    suspend fun batchSleepScore(dates: List<String>): List<Triple<String, Int, String>>? {
        val dao = db.sleepScoreDao()
        val now = System.currentTimeMillis()
        val results = mutableListOf<Triple<String, Int, String>>()
        val uncachedDates = mutableListOf<String>()

        for (date in dates) {
            val cached = dao.getByDate(date)
            if (cached != null && !isStale(cached.cachedAt, SLEEP_SCORE_TTL_MS)) {
                results.add(Triple(date, cached.score, cached.grade))
            } else {
                uncachedDates.add(date)
            }
        }

        if (uncachedDates.isNotEmpty()) {
            // Try Firestore first for uncached dates
            try {
                val fsScores = FirestoreHealthRepository.getCachedSleepScores(
                    uncachedDates.min(), uncachedDates.max()
                )
                val foundInFs = mutableListOf<String>()
                for (date in uncachedDates) {
                    val fs = fsScores[date]
                    if (fs != null && fs.first > 0) {
                        results.add(Triple(date, fs.first, fs.second))
                        dao.insertAll(listOf(CachedSleepScore(date, fs.first, fs.second, now)))
                        foundInFs.add(date)
                    }
                }
                uncachedDates.removeAll(foundInFs)
                if (foundInFs.isNotEmpty()) Log.d(TAG, "Batch score: ${foundInFs.size} from Firestore")
            } catch (e: CancellationException) { throw e
            } catch (_: Exception) { /* Firestore lookup failed, fall through to API */ }
        }

        if (uncachedDates.isNotEmpty()) {
            Log.d(TAG, "Batch score: ${results.size} cached, ${uncachedDates.size} to fetch from API")
            val fetched = SleepAlfaApiClient(BuildConfig.BACKEND_URL).batchSleepScore(uncachedDates)
            if (fetched != null) {
                val toInsert = fetched.map { (d, s, g) -> CachedSleepScore(d, s, g, now) }
                dao.insertAll(toInsert)
                results.addAll(fetched)
            }
        } else {
            Log.d(TAG, "Batch score: all ${dates.size} from cache")
        }

        return if (results.isNotEmpty()) results else null
    }

    // ── Insights cache methods ───────────────────────────────

    /** Insights considered stale after 6 hours (same as sleep scores). */
    private const val INSIGHT_TTL_MS = 6 * 60 * 60 * 1000L

    suspend fun getCachedInsights(date: String): String? {
        val dao = db.insightDao()
        val cached = dao.getByDate(date) ?: return null
        if (isStale(cached.cachedAt, INSIGHT_TTL_MS)) {
            Log.d(TAG, "Insight cache stale for $date")
            return null
        }
        Log.d(TAG, "Insight cache hit: $date")
        return cached.jsonData
    }

    suspend fun saveInsights(date: String, jsonData: String) {
        db.insightDao().insert(CachedInsight(date, jsonData, System.currentTimeMillis()))
        Log.d(TAG, "Insights cached for $date")
    }

    // ── Invalidation ────────────────────────────────────────────

    suspend fun invalidateDateRange(startDate: String, endDate: String) {
        Log.d(TAG, "Invalidating cache: $startDate to $endDate")
        db.healthRecordDao().deleteByDateRange(startDate, endDate)
        db.sleepScoreDao().deleteByDateRange(startDate, endDate)
        // Clear any range tracking that overlaps with the invalidated dates
        fetchedRanges.keys.removeAll { key ->
            val parts = key.split("|")
            parts.size == 3 && parts[1] <= endDate && parts[2] >= startDate
        }
    }

    // ── Eviction ────────────────────────────────────────────────

    suspend fun evictOldEntries() {
        val cutoffMs = System.currentTimeMillis() - EVICTION_DAYS * 24 * 60 * 60 * 1000L
        db.healthRecordDao().deleteOlderThan(cutoffMs)
        db.sleepScoreDao().deleteOlderThan(cutoffMs)
        db.insightDao().deleteOlderThan(cutoffMs)
        Log.d(TAG, "Evicted cache entries older than $EVICTION_DAYS days")
    }

    suspend fun clearAll() {
        db.clearAllTables()
        fetchedRanges.clear()
        Log.d(TAG, "All cache tables cleared")
    }

    // ── Private helpers ─────────────────────────────────────────

    private suspend fun getCachedHealthRecords(
        metricType: String,
        startDate: String,
        endDate: String
    ): List<Map<String, Any?>>? {
        // Only return cached data if this EXACT range was fetched in this session
        val key = rangeKey(metricType, startDate, endDate)
        val fetchedAt = fetchedRanges[key] ?: return null
        if (isStale(fetchedAt, HEALTH_RECORD_TTL_MS)) {
            fetchedRanges.remove(key)
            return null
        }

        val dao = db.healthRecordDao()
        val records = dao.getByDateRange(metricType, startDate, endDate)
        if (records.isEmpty()) {
            // Room returned 0 records — re-fetch to be safe
            fetchedRanges.remove(key)
            return null
        }
        Log.d(TAG, "Cache hit: $metricType $startDate..$endDate (${records.size} records)")
        return records.map { jsonToMap(it.jsonData) }
    }

    private suspend fun getCachedScores(
        startDate: String,
        endDate: String
    ): Map<String, Pair<Int, String>>? {
        val dao = db.sleepScoreDao()
        val scores = dao.getByDateRange(startDate, endDate)
        if (scores.isEmpty()) return null

        val oldest = scores.minOf { it.cachedAt }
        if (isStale(oldest, SLEEP_SCORE_TTL_MS)) return null

        Log.d(TAG, "Score cache hit: $startDate..$endDate (${scores.size} scores)")
        return scores.associate { it.date to (it.score to it.grade) }
    }

    private suspend fun saveHealthRecords(metricType: String, records: List<Map<String, Any?>>) {
        if (records.isEmpty()) return
        val now = System.currentTimeMillis()
        val entities = records.map { rec ->
            // Sleep session docs use startDate/startTime; biometric/activity docs use collectionDate/collectionTime.
            val collectionDate = rec["collectionDate"] as? String
                ?: rec["startDate"] as? String
                ?: (rec["collectionTime"] as? String)?.take(10)
                ?: (rec["startTime"] as? String)?.take(10)
                ?: ""
            val collectionTime = rec["collectionTime"] as? String
                ?: rec["startTime"] as? String
                ?: ""
            CachedHealthRecord(
                id = deterministicId(metricType, collectionDate, collectionTime),
                metricType = metricType,
                collectionDate = collectionDate,
                collectionTime = collectionTime,
                jsonData = mapToJson(rec),
                cachedAt = now
            )
        }
        db.healthRecordDao().insertAll(entities)
        Log.d(TAG, "Saved ${entities.size} $metricType records to cache")
    }

    private suspend fun saveSleepScores(scores: Map<String, Pair<Int, String>>) {
        if (scores.isEmpty()) return
        val now = System.currentTimeMillis()
        val entities = scores.map { (date, pair) ->
            CachedSleepScore(date, pair.first, pair.second, now)
        }
        db.sleepScoreDao().insertAll(entities)
    }

    private fun filterRecentSleep(records: List<Map<String, Any?>>, windowHours: Int): List<Map<String, Any?>> {
        val deduplicated = records
            .groupBy { it["startTime"] as? String ?: "" }
            .filter { it.key.isNotEmpty() }
            .map { (_, recs) -> recs.first() }
            .sortedByDescending { it["startTime"] as? String ?: "" }

        if (deduplicated.isEmpty()) return emptyList()

        val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US)
        val latestStart = deduplicated.first()["startTime"] as? String
            ?: return listOf(deduplicated.first())
        val latestDate = try { isoFmt.parse(latestStart) } catch (_: Exception) { null }
            ?: return listOf(deduplicated.first())

        val cutoff = latestDate.time - windowHours * 3600_000L
        return deduplicated.filter { rec ->
            val t = rec["startTime"] as? String ?: return@filter false
            val d = try { isoFmt.parse(t) } catch (_: Exception) { null } ?: return@filter false
            d.time >= cutoff
        }
    }

    private fun deterministicId(metricType: String, date: String, time: String): String {
        val raw = "$metricType|$date|$time"
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(raw.toByteArray()).joinToString("") { "%02x".format(it) }.take(20)
    }

    private fun mapToJson(map: Map<String, Any?>): String = gson.toJson(map)

    private fun jsonToMap(json: String): Map<String, Any?> {
        return gson.fromJson(json, mapType) ?: emptyMap()
    }

    private fun isStale(cachedAt: Long, ttlMs: Long): Boolean {
        return System.currentTimeMillis() - cachedAt > ttlMs
    }
}

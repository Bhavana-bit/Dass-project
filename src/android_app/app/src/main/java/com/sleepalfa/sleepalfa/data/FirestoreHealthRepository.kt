package com.sleepalfa.sleepalfa.data

import com.google.firebase.Timestamp
import com.google.firebase.auth.ktx.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.ktx.firestore
import com.google.firebase.ktx.Firebase
import com.sleepalfa.sleepalfa.extraction.models.*
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Uploads ring health data to Firestore and queries past sync sessions.
 *
 * Firestore structure:
 *   users/{uid}/syncSessions/{sessionId}   – one doc per manual sync
 *   users/{uid}/healthRecords/{recordId}   – individual health readings
 */
object FirestoreHealthRepository {

    private val db get() = Firebase.firestore
    private val uid get() = Firebase.auth.currentUser?.uid

    /** ISO formats used by the ring data extractor. */
    private val isoFormats = arrayOf(
        "yyyy-MM-dd'T'HH:mm:ssZ",
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd HH:mm:ss"
    )

    /**
     * Upload a batch of health records as a new sync session.
     * Returns the generated session ID, or null on failure.
     */
    suspend fun uploadSyncSession(
        records: List<HealthRecord>,
        deviceMac: String,
        source: String = "BLE"
    ): String? {
        val id = uid ?: return null
        if (records.isEmpty()) return null

        val userDoc = db.collection("users").document(id)
        val sessionRef = userDoc.collection("syncSessions").document()

        // Collect unique metric types in this batch
        val metricTypes = records.map { it.metricType.name }.distinct()

        // Write session metadata with pending status
        sessionRef.set(
            mapOf(
                "syncedAt" to FieldValue.serverTimestamp(),
                "deviceMac" to deviceMac,
                "deviceModel" to (records.firstOrNull()?.deviceModel ?: ""),
                "recordCount" to records.size,
                "source" to source,
                "metricTypes" to metricTypes,
                "syncStatus" to "pending"
            )
        ).await()

        // Write health records in batches of 400 (Firestore batch limit is 500)
        var allSucceeded = true
        records.chunked(400).forEach { chunk ->
            try {
                val batch = db.batch()
                for (record in chunk) {
                    val docId = deterministicDocId(record)
                    val docRef = userDoc.collection("healthRecords").document(docId)
                    batch.set(docRef, recordToMap(record, sessionRef.id))
                }
                batch.commit().await()
            } catch (_: Exception) {
                allSucceeded = false
            }
        }

        // Update sync status based on outcome
        val finalStatus = if (allSucceeded) "completed" else "partial_failed"
        sessionRef.update("syncStatus", finalStatus).await()

        // Update lastSyncedAt on user document
        if (allSucceeded) {
            userDoc.update("lastSyncedAt", FieldValue.serverTimestamp()).await()
        }

        return sessionRef.id
    }

    /**
     * Get the last [limit] sync sessions, newest first.
     * Works offline via Firestore cache.
     */
    suspend fun getRecentSyncSessions(limit: Int = 10): List<SyncSessionSummary> {
        val id = uid ?: return emptyList()
        val snaps = db.collection("users").document(id)
            .collection("syncSessions")
            .orderBy("syncedAt", Query.Direction.DESCENDING)
            .limit(limit.toLong())
            .get()
            .await()

        return snaps.documents.mapNotNull { doc ->
            SyncSessionSummary(
                sessionId = doc.id,
                syncedAt = doc.getTimestamp("syncedAt")?.toDate(),
                deviceMac = doc.getString("deviceMac") ?: "",
                recordCount = doc.getLong("recordCount")?.toInt() ?: 0,
                source = doc.getString("source") ?: "",
                metricTypes = (doc.get("metricTypes") as? List<*>)
                    ?.filterIsInstance<String>() ?: emptyList()
            )
        }
    }

    /**
     * Get all health records for a specific sync session.
     */
    suspend fun getRecordsForSession(sessionId: String): List<Map<String, Any?>> {
        val id = uid ?: return emptyList()
        val snaps = db.collection("users").document(id)
            .collection("healthRecords")
            .whereEqualTo("syncSessionId", sessionId)
            .orderBy("collectionTime", Query.Direction.DESCENDING)
            .get()
            .await()

        return snaps.documents.map { it.data ?: emptyMap() }
    }

    /**
     * Get the latest health record for a given metric type.
     * Returns the raw Firestore document fields, or null if none found.
     */
    suspend fun getLatestRecord(metricType: String): Map<String, Any?>? {
        val id = uid ?: return null
        val snaps = db.collection("users").document(id)
            .collection("healthRecords")
            .whereEqualTo("metricType", metricType)
            .orderBy("collectionTime", Query.Direction.DESCENDING)
            .limit(1)
            .get()
            .await()
        return snaps.documents.firstOrNull()?.data
    }

    /**
     * Get sleep records from the last 24 hours (based on the latest sleep record's startTime).
     * Deduplicates by startTime to avoid counting the same session multiple times.
     */
    suspend fun getRecentSleepRecords(windowHours: Int = 24): List<Map<String, Any?>> {
        val id = uid ?: return emptyList()
        val snaps = db.collection("users").document(id)
            .collection("healthRecords")
            .whereEqualTo("metricType", "SLEEP")
            .orderBy("collectionTime", Query.Direction.DESCENDING)
            .get()
            .await()

        val all = snaps.documents.mapNotNull { it.data }
        if (all.isEmpty()) return emptyList()

        // Deduplicate by startTime — keeps the latest version of each sleep session
        val deduplicated = all
            .groupBy { it["startTime"] as? String ?: "" }
            .filter { it.key.isNotEmpty() }
            .map { (_, records) -> records.first() } // first = most recent upload
            .sortedByDescending { it["startTime"] as? String ?: "" }

        if (deduplicated.isEmpty()) return emptyList()

        // Use startTime (actual sleep time) for the window, not collectionTime
        val isoFmt = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", java.util.Locale.US)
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

    /**
     * Get all sport records whose collectionTime falls on the given date string prefix
     * (e.g. "2026-03-08") to compute daily step totals.
     */
    suspend fun getSportRecordsForDate(datePrefix: String): List<Map<String, Any?>> {
        val id = uid ?: return emptyList()
        val snaps = db.collection("users").document(id)
            .collection("healthRecords")
            .whereEqualTo("metricType", "SPORT")
            .orderBy("collectionTime", Query.Direction.DESCENDING)
            .get()
            .await()

        return snaps.documents
            .mapNotNull { it.data }
            .filter { (it["collectionTime"] as? String)?.startsWith(datePrefix) == true }
    }

    /**
     * Get all sport records from the most recent day that has data.
     * Falls back to empty list if no sport records exist.
     */
    suspend fun getLatestDaySportRecords(): List<Map<String, Any?>> {
        val id = uid ?: return emptyList()
        val snaps = db.collection("users").document(id)
            .collection("healthRecords")
            .whereEqualTo("metricType", "SPORT")
            .orderBy("collectionTime", Query.Direction.DESCENDING)
            .get()
            .await()

        val all = snaps.documents.mapNotNull { it.data }
        if (all.isEmpty()) return emptyList()

        // Extract date prefix (yyyy-MM-dd) from the latest record
        val latestTime = all.first()["collectionTime"] as? String ?: return emptyList()
        val latestDate = latestTime.substringBefore("T")

        return all.filter { (it["collectionTime"] as? String)?.startsWith(latestDate) == true }
    }

    // ── Mapping helpers ─────────────────────────────────────────

    /**
     * Query health records for a metric type within a date range (inclusive).
     * Uses `collectionDate` (YYYY-MM-DD) for efficient filtering.
     */
    suspend fun getHealthRecordsForDateRange(
        metricType: String,
        startDate: String,
        endDate: String
    ): List<Map<String, Any?>> {
        val id = uid ?: return emptyList()
        val snaps = db.collection("users").document(id)
            .collection("healthRecords")
            .whereEqualTo("metricType", metricType)
            .whereGreaterThanOrEqualTo("collectionDate", startDate)
            .whereLessThanOrEqualTo("collectionDate", endDate)
            .orderBy("collectionDate", Query.Direction.DESCENDING)
            .get()
            .await()
        return snaps.documents.mapNotNull { it.data }
    }

    /**
     * Query SLEEP records within a date range, deduplicated by startTime.
     */
    suspend fun getSleepRecordsForDateRange(
        startDate: String,
        endDate: String
    ): List<Map<String, Any?>> {
        val all = getHealthRecordsForDateRange("SLEEP", startDate, endDate)
        return all
            .groupBy { it["startTime"] as? String ?: "" }
            .filter { it.key.isNotEmpty() }
            .map { (_, records) -> records.first() }
            .sortedByDescending { it["startTime"] as? String ?: "" }
    }

    /**
     * Get the latest value per day for a metric type over the last [days] days.
     * Returns a list of (date, record) pairs ordered oldest-first.
     */
    suspend fun getDailyMetricValues(
        metricType: String,
        days: Int
    ): List<Pair<String, Map<String, Any?>>> {
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        val cal = java.util.Calendar.getInstance()
        val endDate = fmt.format(cal.time)
        cal.add(java.util.Calendar.DAY_OF_MONTH, -(days - 1))
        val startDate = fmt.format(cal.time)

        val records = getHealthRecordsForDateRange(metricType, startDate, endDate)
        return records
            .groupBy { it["collectionDate"] as? String ?: (it["collectionTime"] as? String)?.take(10) ?: "" }
            .filter { it.key.isNotEmpty() }
            .map { (date, recs) -> date to recs.first() }
            .sortedBy { it.first }
    }

    /**
     * Read cached sleep scores from `sleepScores` subcollection.
     * Returns a map of date -> (score, grade).
     */
    suspend fun getCachedSleepScores(
        startDate: String,
        endDate: String
    ): Map<String, Pair<Int, String>> {
        val id = uid ?: return emptyMap()
        val snaps = db.collection("users").document(id)
            .collection("sleepScores")
            .whereGreaterThanOrEqualTo(com.google.firebase.firestore.FieldPath.documentId(), startDate)
            .whereLessThanOrEqualTo(com.google.firebase.firestore.FieldPath.documentId(), endDate)
            .get()
            .await()
        val result = mutableMapOf<String, Pair<Int, String>>()
        for (doc in snaps.documents) {
            val score = doc.getLong("score")?.toInt() ?: continue
            val grade = doc.getString("grade") ?: continue
            result[doc.id] = score to grade
        }
        return result
    }

    // ── Mapping helpers (private) ───────────────────────────────

    /**
     * Produce a deterministic Firestore document ID from a record's key fields.
     * Same data from the ring always maps to the same doc ID, so re-syncing
     * overwrites the existing document instead of creating duplicates.
     */
    private fun deterministicDocId(record: HealthRecord): String {
        val raw = "${record.metricType.name}|${record.collectionTime}|${record.deviceMac}"
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(raw.toByteArray()).joinToString("") { "%02x".format(it) }.take(20)
    }

    /** Parse an ISO-like timestamp string into a Firestore Timestamp, or null. */
    private fun parseToTimestamp(isoStr: String): Timestamp? {
        for (fmt in isoFormats) {
            try {
                val date = SimpleDateFormat(fmt, Locale.US).parse(isoStr)
                if (date != null) return Timestamp(date)
            } catch (_: Exception) { /* try next */ }
        }
        return null
    }

    private fun recordToMap(record: HealthRecord, sessionId: String): Map<String, Any?> {
        val base = mutableMapOf<String, Any?>(
            "syncSessionId" to sessionId,
            "metricType" to record.metricType.name,
            "collectionTime" to record.collectionTime,
            "collectionDate" to record.collectionTime.take(10),
            "collectionTimestamp" to parseToTimestamp(record.collectionTime),
            "deviceMac" to record.deviceMac,
            "deviceModel" to record.deviceModel,
            "userId" to (Firebase.auth.currentUser?.uid ?: record.userId),
            "uploadedAt" to FieldValue.serverTimestamp()
        )

        // Add metric-specific fields
        when (record) {
            is HeartRateRecord -> base["heartRate"] = record.heartRate
            is BloodOxygenRecord -> base["spo2"] = record.spo2
            is BloodPressureRecord -> {
                base["systolic"] = record.systolic
                base["diastolic"] = record.diastolic
            }
            is BloodSugarRecord -> base["bloodSugar"] = record.bloodSugar
            is HrvRecord -> base["hrv"] = record.hrv
            is TemperatureRecord -> base["temperature"] = record.temperature
            is BreathingRateRecord -> base["breathingRate"] = record.breathingRate
            is SleepRecord -> {
                base["startTime"] = record.startTime
                base["endTime"] = record.endTime
                base["sleepDurationMinutes"] = record.sleepDurationMinutes
                base["deepSleepMinutes"] = record.deepSleepMinutes
                base["deepSleepCount"] = record.deepSleepCount
                base["lightSleepMinutes"] = record.lightSleepMinutes
                base["lightSleepCount"] = record.lightSleepCount
                base["remMinutes"] = record.remMinutes
                base["wakeMinutes"] = record.wakeMinutes
                base["wakeCount"] = record.wakeCount
                base["sleepPhases"] = record.phases.map { phase ->
                    mapOf(
                        "type" to phase.sleepTypeLabel.lowercase(),
                        "durationMinutes" to (phase.durationSeconds / 60),
                        "startTimestamp" to phase.startTimestamp
                    )
                }
            }
            is SportRecord -> {
                base["steps"] = record.steps
                base["calories"] = record.calories
                base["distance"] = record.distance
            }
            is EcgRecord -> {
                base["heartRate"] = record.heartRate
                base["hrv"] = record.hrv
            }
            else -> { /* other types stored with base fields only */ }
        }

        return base
    }

    /** Lightweight summary of a sync session for display in the UI. */
    data class SyncSessionSummary(
        val sessionId: String,
        val syncedAt: java.util.Date?,
        val deviceMac: String,
        val recordCount: Int,
        val source: String,
        val metricTypes: List<String>
    )
}

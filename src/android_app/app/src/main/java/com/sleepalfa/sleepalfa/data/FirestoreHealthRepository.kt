package com.sleepalfa.sleepalfa.data

import com.google.firebase.auth.ktx.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.ktx.firestore
import com.google.firebase.ktx.Firebase
import com.sleepalfa.sleepalfa.extraction.models.*
import kotlinx.coroutines.tasks.await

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

        // Write session metadata
        sessionRef.set(
            mapOf(
                "syncedAt" to FieldValue.serverTimestamp(),
                "deviceMac" to deviceMac,
                "deviceModel" to (records.firstOrNull()?.deviceModel ?: ""),
                "recordCount" to records.size,
                "source" to source,
                "metricTypes" to metricTypes
            )
        ).await()

        // Write health records in batches of 500 (Firestore batch limit)
        records.chunked(400).forEach { chunk ->
            val batch = db.batch()
            for (record in chunk) {
                val docRef = userDoc.collection("healthRecords").document(record.recordId)
                batch.set(docRef, recordToMap(record, sessionRef.id))
            }
            batch.commit().await()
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

    private fun recordToMap(record: HealthRecord, sessionId: String): Map<String, Any?> {
        val base = mutableMapOf<String, Any?>(
            "syncSessionId" to sessionId,
            "metricType" to record.metricType.name,
            "collectionTime" to record.collectionTime,
            "deviceMac" to record.deviceMac,
            "deviceModel" to record.deviceModel,
            "userId" to record.userId,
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
                base["lightSleepMinutes"] = record.lightSleepMinutes
                base["remMinutes"] = record.remMinutes
                base["wakeMinutes"] = record.wakeMinutes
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

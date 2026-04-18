package com.sleepalfa.sleepalfa.data

import com.google.firebase.auth.ktx.auth
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.ktx.firestore
import com.google.firebase.ktx.Firebase
import com.sleepalfa.sleepalfa.data.ingest.FirestoreSchema
import com.sleepalfa.sleepalfa.data.ingest.HealthIngestPipeline
import com.sleepalfa.sleepalfa.extraction.models.HealthRecord
import kotlinx.coroutines.tasks.await

/**
 * Thin façade over the [HealthIngestPipeline] for writes and Firestore
 * queries for reads.
 *
 * Firestore layout (schema v2):
 * ```
 * users/{uid}/syncSessions/{autoId}                 // per-sync audit
 * users/{uid}/sleepSessions/{sid}                   // one doc per night
 * users/{uid}/sleepSessions/{sid}/biometrics/{bid}  // in-session vitals
 * users/{uid}/biometrics/{bid}                      // out-of-session vitals
 * users/{uid}/activityRecords/{aid}                 // sport / ecg / composite
 * users/{uid}/sleepScores/{YYYY-MM-DD}              // cached scores
 * ```
 *
 * The pipeline handles all deduplication (see
 * [com.sleepalfa.sleepalfa.data.ingest.SleepSessionReconciler]); this class
 * only orchestrates the sync-session envelope + read queries.
 */
object FirestoreHealthRepository {

    private val db get() = Firebase.firestore
    private val uid get() = Firebase.auth.currentUser?.uid

    /**
     * Run one BLE sync through the ingest pipeline.
     *
     * @return the sync-session doc id, or `null` if the user is unauthenticated
     *         or [records] is empty.
     */
    suspend fun uploadSyncSession(
        records: List<HealthRecord>,
        deviceMac: String,
        source: String = "BLE"
    ): String? {
        val id = uid ?: return null
        if (records.isEmpty()) return null

        val userDoc = db.collection(FirestoreSchema.USERS).document(id)
        val sessionRef = userDoc.collection(FirestoreSchema.SYNC_SESSIONS).document()

        val metricTypes = records.map { it.metricType.name }.distinct()
        sessionRef.set(
            mapOf(
                "syncedAt" to FieldValue.serverTimestamp(),
                FirestoreSchema.FIELD_DEVICE_MAC to deviceMac,
                FirestoreSchema.FIELD_DEVICE_MODEL to (records.firstOrNull()?.deviceModel ?: ""),
                "recordCount" to records.size,
                "source" to source,
                "metricTypes" to metricTypes,
                "syncStatus" to "pending",
                FirestoreSchema.FIELD_SCHEMA_VERSION to FirestoreSchema.SCHEMA_VERSION
            )
        ).await()

        val result = HealthIngestPipeline(db, id).ingest(records, sessionRef.id)

        val finalStatus = if (result.success) "completed" else "partial_failed"
        sessionRef.update(
            mapOf(
                "syncStatus" to finalStatus,
                "sessionsWritten" to result.sessionsWritten,
                "sessionsDeleted" to result.sessionsDeleted,
                "biometricsInSession" to result.biometricsInSession,
                "biometricsFlat" to result.biometricsFlat,
                "activityRecords" to result.activityRecords,
                "flatBiometricsReparented" to result.flatBiometricsReparented
            )
        ).await()

        if (result.success) {
            userDoc.update("lastSyncedAt", FieldValue.serverTimestamp()).await()
        }
        return sessionRef.id
    }

    // ── Sleep sessions ─────────────────────────────────────────

    suspend fun getRecentSleepRecords(windowHours: Int = 24): List<Map<String, Any?>> {
        val id = uid ?: return emptyList()
        val snaps = db.collection(FirestoreSchema.USERS).document(id)
            .collection(FirestoreSchema.SLEEP_SESSIONS)
            .orderBy(FirestoreSchema.FIELD_START_TS, Query.Direction.DESCENDING)
            .get()
            .await()

        val all = snaps.documents.mapNotNull { it.data }
        if (all.isEmpty()) return emptyList()

        val latestStartMs = (all.first()[FirestoreSchema.FIELD_START_TS]
                as? com.google.firebase.Timestamp)?.toDate()?.time
            ?: return all
        val cutoff = latestStartMs - windowHours * 3600_000L
        return all.filter { rec ->
            val ts = rec[FirestoreSchema.FIELD_START_TS] as? com.google.firebase.Timestamp
            ts != null && ts.toDate().time >= cutoff
        }
    }

    suspend fun getSleepRecordsForDateRange(
        startDate: String,
        endDate: String
    ): List<Map<String, Any?>> {
        val id = uid ?: return emptyList()
        val snaps = db.collection(FirestoreSchema.USERS).document(id)
            .collection(FirestoreSchema.SLEEP_SESSIONS)
            .whereGreaterThanOrEqualTo(FirestoreSchema.FIELD_START_DATE, startDate)
            .whereLessThanOrEqualTo(FirestoreSchema.FIELD_START_DATE, endDate)
            .orderBy(FirestoreSchema.FIELD_START_DATE, Query.Direction.DESCENDING)
            .get()
            .await()
        return snaps.documents.mapNotNull { doc ->
            doc.data?.toMutableMap()?.apply { this["_docId"] = doc.id }
        }
    }

    // ── In-session biometric reads ─────────────────────────────

    /**
     * Read all biometric records stored under a specific sleep session.
     * Path: users/{uid}/sleepSessions/{sessionId}/biometrics
     */
    suspend fun getBiometricsForSleepSession(
        sessionId: String
    ): List<Map<String, Any?>> {
        val id = uid ?: return emptyList()
        val snaps = db.collection(FirestoreSchema.USERS).document(id)
            .collection(FirestoreSchema.SLEEP_SESSIONS).document(sessionId)
            .collection(FirestoreSchema.BIOMETRICS)
            .get()
            .await()
        return snaps.documents.mapNotNull { it.data }
    }

    // ── Biometric / activity reads ─────────────────────────────

    /**
     * Reads records for a metric type within a date range. Routes to the
     * correct collection based on the metric's [StorageClass].
     */
    suspend fun getHealthRecordsForDateRange(
        metricType: String,
        startDate: String,
        endDate: String
    ): List<Map<String, Any?>> {
        val id = uid ?: return emptyList()
        if (metricType == "SLEEP") return getSleepRecordsForDateRange(startDate, endDate)

        val storageClass = runCatching {
            com.sleepalfa.sleepalfa.data.ingest.MetricClassification.classOf(
                com.sleepalfa.sleepalfa.extraction.models.HealthMetricType.valueOf(metricType)
            )
        }.getOrNull() ?: com.sleepalfa.sleepalfa.data.ingest.StorageClass.ACTIVITY

        val userDoc = db.collection(FirestoreSchema.USERS).document(id)
        val results = ArrayList<Map<String, Any?>>()

        when (storageClass) {
            com.sleepalfa.sleepalfa.data.ingest.StorageClass.BIOMETRIC -> {
                // Flat
                results += userDoc.collection(FirestoreSchema.BIOMETRICS)
                    .whereEqualTo(FirestoreSchema.FIELD_METRIC_TYPE, metricType)
                    .whereGreaterThanOrEqualTo(FirestoreSchema.FIELD_COLLECTION_DATE, startDate)
                    .whereLessThanOrEqualTo(FirestoreSchema.FIELD_COLLECTION_DATE, endDate)
                    .get().await().documents.mapNotNull { it.data }
                // In-session — collection-group, filter by user.
                results += db.collectionGroup(FirestoreSchema.BIOMETRICS)
                    .whereEqualTo(FirestoreSchema.FIELD_USER_ID, id)
                    .whereEqualTo(FirestoreSchema.FIELD_METRIC_TYPE, metricType)
                    .whereGreaterThanOrEqualTo(FirestoreSchema.FIELD_COLLECTION_DATE, startDate)
                    .whereLessThanOrEqualTo(FirestoreSchema.FIELD_COLLECTION_DATE, endDate)
                    .get().await().documents.mapNotNull { it.data }
            }
            com.sleepalfa.sleepalfa.data.ingest.StorageClass.ACTIVITY -> {
                results += userDoc.collection(FirestoreSchema.ACTIVITY_RECORDS)
                    .whereEqualTo(FirestoreSchema.FIELD_METRIC_TYPE, metricType)
                    .whereGreaterThanOrEqualTo(FirestoreSchema.FIELD_COLLECTION_DATE, startDate)
                    .whereLessThanOrEqualTo(FirestoreSchema.FIELD_COLLECTION_DATE, endDate)
                    .get().await().documents.mapNotNull { it.data }
            }
            com.sleepalfa.sleepalfa.data.ingest.StorageClass.SLEEP_SESSION -> { /* handled above */ }
        }

        // Deduplicate: flat and collection-group queries can return the same documents
        val seen = HashSet<String>()
        val deduplicated = results.filter { rec ->
            val key = "${rec[FirestoreSchema.FIELD_METRIC_TYPE]}|${rec["collectionTime"]}|${rec["deviceMac"]}"
            seen.add(key)
        }

        return deduplicated.sortedByDescending {
            it[FirestoreSchema.FIELD_COLLECTION_DATE] as? String ?: ""
        }
    }

    // ── Sleep-score cache ──────────────────────────────────────

    suspend fun getCachedSleepScores(
        startDate: String,
        endDate: String
    ): Map<String, Pair<Int, String>> {
        val id = uid ?: return emptyMap()
        val snaps = db.collection(FirestoreSchema.USERS).document(id)
            .collection(FirestoreSchema.SLEEP_SCORES)
            .whereGreaterThanOrEqualTo(FieldPath.documentId(), startDate)
            .whereLessThanOrEqualTo(FieldPath.documentId(), endDate)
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

}

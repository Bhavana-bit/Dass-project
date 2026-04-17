package com.sleepalfa.sleepalfa.data.ingest

import com.sleepalfa.sleepalfa.extraction.models.HealthMetricType

/**
 * Single source of truth for Firestore collection paths and field names
 * used by the health-ingest pipeline. Keeping these as constants prevents
 * string drift between writer, reader, and backend.
 *
 * Shape (schema v2):
 * ```
 * users/{uid}/syncSessions/{autoId}                 // per-BLE-sync audit
 * users/{uid}/sleepSessions/{sid}                   // one doc per night
 * users/{uid}/sleepSessions/{sid}/biometrics/{bid}  // in-session vitals
 * users/{uid}/biometrics/{bid}                      // out-of-session vitals
 * users/{uid}/activityRecords/{aid}                 // sport / ecg / composite
 * users/{uid}/sleepScores/{YYYY-MM-DD}              // cached scores
 * users/{uid}/reports/{autoId}                      // generated reports
 * ```
 */
internal object FirestoreSchema {

    const val SCHEMA_VERSION = 2

    // ── Collections ────────────────────────────────────────────
    const val USERS = "users"
    const val SYNC_SESSIONS = "syncSessions"
    const val SLEEP_SESSIONS = "sleepSessions"
    const val BIOMETRICS = "biometrics"
    const val ACTIVITY_RECORDS = "activityRecords"
    const val SLEEP_SCORES = "sleepScores"

    // ── Common fields ──────────────────────────────────────────
    const val FIELD_METRIC_TYPE = "metricType"
    const val FIELD_COLLECTION_TIME = "collectionTime"
    const val FIELD_COLLECTION_DATE = "collectionDate"
    const val FIELD_COLLECTION_TS = "collectionTimestamp"
    const val FIELD_DEVICE_MAC = "deviceMac"
    const val FIELD_DEVICE_MODEL = "deviceModel"
    const val FIELD_USER_ID = "userId"
    const val FIELD_UPLOADED_AT = "uploadedAt"
    const val FIELD_SYNC_SESSION_ID = "syncSessionId"
    const val FIELD_SCHEMA_VERSION = "schemaVersion"

    // ── Session fields ─────────────────────────────────────────
    const val FIELD_START_TIME = "startTime"
    const val FIELD_END_TIME = "endTime"
    const val FIELD_START_TS = "startTimestamp"
    const val FIELD_END_TS = "endTimestamp"
    const val FIELD_START_DATE = "startDate"
    const val FIELD_END_DATE = "endDate"
    const val FIELD_SLEEP_SESSION_ID = "sleepSessionId"
    const val FIELD_CREATED_AT = "createdAt"
    const val FIELD_UPDATED_AT = "updatedAt"
}

/**
 * How each metric type is persisted. Drives the [RecordPartitioner]; adding a
 * new metric = add a mapping here (OCP).
 */
internal enum class StorageClass {
    /** A sleep container (one doc per night). */
    SLEEP_SESSION,

    /** A point-in-time vital that may or may not fall inside a sleep session. */
    BIOMETRIC,

    /** Activity / diagnostic record; always flat, never session-scoped. */
    ACTIVITY
}

internal object MetricClassification {

    private val table: Map<HealthMetricType, StorageClass> = mapOf(
        HealthMetricType.SLEEP to StorageClass.SLEEP_SESSION,

        HealthMetricType.HEART_RATE to StorageClass.BIOMETRIC,
        HealthMetricType.BLOOD_OXYGEN to StorageClass.BIOMETRIC,
        HealthMetricType.HRV to StorageClass.BIOMETRIC,
        HealthMetricType.BREATHING_RATE to StorageClass.BIOMETRIC,
        HealthMetricType.TEMPERATURE to StorageClass.BIOMETRIC,
        HealthMetricType.BLOOD_PRESSURE to StorageClass.BIOMETRIC,
        HealthMetricType.BLOOD_SUGAR to StorageClass.BIOMETRIC,

        HealthMetricType.SPORT to StorageClass.ACTIVITY,
        HealthMetricType.SPORT_MODE to StorageClass.ACTIVITY,
        HealthMetricType.ECG to StorageClass.ACTIVITY,
        HealthMetricType.ECG_VOLTAGE to StorageClass.ACTIVITY,
        HealthMetricType.COMPOSITE to StorageClass.ACTIVITY,
        HealthMetricType.COMPREHENSIVE_MEASURE to StorageClass.ACTIVITY,
        HealthMetricType.BODY_DATA to StorageClass.ACTIVITY
    )

    fun classOf(metric: HealthMetricType): StorageClass =
        table[metric] ?: StorageClass.ACTIVITY
}

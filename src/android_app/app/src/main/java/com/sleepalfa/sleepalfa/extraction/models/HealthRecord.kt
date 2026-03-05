package com.sleepalfa.sleepalfa.extraction.models

/**
 * Base interface for all health records retrieved from any device.
 * Every record has a unique ID, a collection timestamp, and device provenance.
 *
 * Platform-agnostic: no Android imports required.
 */
interface HealthRecord {
    /** Unique identifier for this record (device/server-assigned). */
    val recordId: String

    /** ISO-8601 or "yyyy-MM-dd HH:mm:ss" formatted collection time. */
    val collectionTime: String

    /** Identifier of the user who owns this record. */
    val userId: String

    /** MAC address or other hardware identifier of the source device. */
    val deviceMac: String

    /** Human-readable model name of the source device. */
    val deviceModel: String

    /** The type of health metric this record represents. */
    val metricType: HealthMetricType
}

/**
 * Enumeration of all supported health metric types.
 * New device integrations add entries here as needed.
 */
enum class HealthMetricType {
    HEART_RATE,
    BLOOD_OXYGEN,
    BLOOD_PRESSURE,
    BLOOD_SUGAR,
    HRV,
    SLEEP,
    SPORT,
    SPORT_MODE,
    TEMPERATURE,
    BREATHING_RATE,
    ECG,
    ECG_VOLTAGE,
    COMPREHENSIVE_MEASURE,
    BODY_DATA,
    COMPOSITE
}

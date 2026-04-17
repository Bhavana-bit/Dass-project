package com.sleepalfa.sleepalfa.data.ingest

import com.google.firebase.Timestamp
import com.sleepalfa.sleepalfa.extraction.models.BloodOxygenRecord
import com.sleepalfa.sleepalfa.extraction.models.BloodPressureRecord
import com.sleepalfa.sleepalfa.extraction.models.BloodSugarRecord
import com.sleepalfa.sleepalfa.extraction.models.BreathingRateRecord
import com.sleepalfa.sleepalfa.extraction.models.HealthRecord
import com.sleepalfa.sleepalfa.extraction.models.HeartRateRecord
import com.sleepalfa.sleepalfa.extraction.models.HrvRecord
import com.sleepalfa.sleepalfa.extraction.models.TemperatureRecord

/**
 * Serialises metric-specific fields onto a base Firestore document.
 *
 * One implementation per metric; [ALL] enumerates the registered ones. Adding
 * a new metric => add a new object and append to [ALL] (OCP \u2014 no changes to
 * the ingest pipeline needed).
 */
internal interface MetricFieldWriter<T : HealthRecord> {
    val recordClass: Class<T>
    fun writeFields(record: T, out: MutableMap<String, Any?>)
}

internal object MetricFieldWriters {

    @Suppress("UNCHECKED_CAST")
    fun writeFor(record: HealthRecord, out: MutableMap<String, Any?>) {
        val writer = ALL.firstOrNull { it.recordClass.isInstance(record) } ?: return
        (writer as MetricFieldWriter<HealthRecord>).writeFields(record, out)
    }

    private val ALL: List<MetricFieldWriter<out HealthRecord>> = listOf(
        object : MetricFieldWriter<HeartRateRecord> {
            override val recordClass = HeartRateRecord::class.java
            override fun writeFields(record: HeartRateRecord, out: MutableMap<String, Any?>) {
                out["heartRate"] = record.heartRate
            }
        },
        object : MetricFieldWriter<BloodOxygenRecord> {
            override val recordClass = BloodOxygenRecord::class.java
            override fun writeFields(record: BloodOxygenRecord, out: MutableMap<String, Any?>) {
                out["spo2"] = record.spo2
            }
        },
        object : MetricFieldWriter<HrvRecord> {
            override val recordClass = HrvRecord::class.java
            override fun writeFields(record: HrvRecord, out: MutableMap<String, Any?>) {
                out["hrv"] = record.hrv
            }
        },
        object : MetricFieldWriter<BreathingRateRecord> {
            override val recordClass = BreathingRateRecord::class.java
            override fun writeFields(record: BreathingRateRecord, out: MutableMap<String, Any?>) {
                out["breathingRate"] = record.breathingRate
            }
        },
        object : MetricFieldWriter<TemperatureRecord> {
            override val recordClass = TemperatureRecord::class.java
            override fun writeFields(record: TemperatureRecord, out: MutableMap<String, Any?>) {
                out["temperature"] = record.temperature
            }
        },
        object : MetricFieldWriter<BloodPressureRecord> {
            override val recordClass = BloodPressureRecord::class.java
            override fun writeFields(record: BloodPressureRecord, out: MutableMap<String, Any?>) {
                out["systolic"] = record.systolic
                out["diastolic"] = record.diastolic
            }
        },
        object : MetricFieldWriter<BloodSugarRecord> {
            override val recordClass = BloodSugarRecord::class.java
            override fun writeFields(record: BloodSugarRecord, out: MutableMap<String, Any?>) {
                out["bloodSugar"] = record.bloodSugar
            }
        }
        // Activity-class records (SPORT, ECG, COMPOSITE, \u2026) intentionally omitted
        // here; see [ActivityMapper] for their writers.
    )
}

/**
 * Builds the Firestore document body for a biometric or activity sample.
 *
 * Separates the "common envelope" (timestamps, provenance, ids) from
 * metric-specific fields (delegated to [MetricFieldWriters] / [ActivityMapper]).
 */
internal class SampleMapper(
    private val userId: String,
    private val syncSessionId: String,
    private val uploadedAt: Any /* FieldValue.serverTimestamp() */
) {

    fun biometric(
        record: HealthRecord,
        sleepSessionId: String?
    ): Map<String, Any?> {
        val base = envelope(record)
        base[FirestoreSchema.FIELD_SYNC_SESSION_ID] = syncSessionId
        if (sleepSessionId != null) {
            base[FirestoreSchema.FIELD_SLEEP_SESSION_ID] = sleepSessionId
        }
        MetricFieldWriters.writeFor(record, base)
        return base
    }

    fun activity(record: HealthRecord): Map<String, Any?> {
        val base = envelope(record)
        base[FirestoreSchema.FIELD_SYNC_SESSION_ID] = syncSessionId
        ActivityMapper.writeFields(record, base)
        return base
    }

    private fun envelope(record: HealthRecord): MutableMap<String, Any?> {
        val ts: Timestamp? = TimestampParser.parse(record.collectionTime)
        return mutableMapOf(
            FirestoreSchema.FIELD_METRIC_TYPE to record.metricType.name,
            FirestoreSchema.FIELD_COLLECTION_TIME to record.collectionTime,
            FirestoreSchema.FIELD_COLLECTION_DATE to TimestampParser.dateOf(record.collectionTime),
            FirestoreSchema.FIELD_COLLECTION_TS to ts,
            FirestoreSchema.FIELD_DEVICE_MAC to record.deviceMac,
            FirestoreSchema.FIELD_DEVICE_MODEL to record.deviceModel,
            FirestoreSchema.FIELD_USER_ID to userId,
            FirestoreSchema.FIELD_UPLOADED_AT to uploadedAt,
            FirestoreSchema.FIELD_SCHEMA_VERSION to FirestoreSchema.SCHEMA_VERSION
        )
    }
}

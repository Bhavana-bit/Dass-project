package com.sleepalfa.sleepalfa.extraction

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.sleepalfa.sleepalfa.extraction.models.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Device-agnostic translator that converts [HealthRecord] objects from any
 * extractor into a standardised, cloud-ready JSON format.
 *
 * Each output record is a self-contained document suitable for individual
 * insertion into a document store (e.g. MongoDB).
 *
 * Design:
 * - [CompositeRecord] is **skipped** — its constituent readings are already
 *   present as individual typed records in the extractor output.
 * - [ComprehensiveMeasureRecord] is **decomposed** into individual
 *   blood_sugar / uric_acid / blood_ketone / lipid_panel records so that
 *   "get last blood_sugar" is one simple query regardless of measurement source.
 * - Deduplication by (metric, timestampMs) removes redundant records that
 *   arise from composite fan-out.
 */
object HealthRecordTranslator {

    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val ISO_FMT = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).apply {
        timeZone = java.util.TimeZone.getTimeZone("UTC")
    }

    // ── Public API ──────────────────────────────────────────────

    /**
     * Convert a full extraction result into a pretty-printed JSON export string.
     *
     * The output envelope:
     * ```
     * {
     *   "exportedAt":    "…",       // ISO-8601
     *   "formatVersion": 1,
     *   "recordCount":   N,
     *   "records":       [ … ]      // individually-insertable documents
     * }
     * ```
     */
    fun toExportJson(
        records: List<HealthRecord>,
        extractorId: String = "unknown"
    ): String {
        val translated = translateAll(records, extractorId)

        val root = JsonObject()
        root.addProperty("exportedAt", ISO_FMT.format(Date()))
        root.addProperty("formatVersion", 1)
        root.addProperty("recordCount", translated.size)

        val arr = JsonArray()
        translated.forEach { arr.add(it) }
        root.add("records", arr)

        return gson.toJson(root)
    }

    /**
     * Translate records into individual clean JSON documents.
     * Handles composite decomposition and deduplication.
     */
    fun translateAll(
        records: List<HealthRecord>,
        extractorId: String = "unknown"
    ): List<JsonObject> {
        val raw = records.flatMap { translateOne(it, extractorId) }

        // De-duplicate by (metric, timestampMs) — keeps first occurrence
        val seen = mutableSetOf<String>()
        return raw.filter { doc ->
            val key = "${doc["metric"].asString}:${doc["timestampMs"].asLong}"
            seen.add(key)
        }
    }

    /**
     * Translate a single [HealthRecord] into zero or more clean JSON documents.
     * Most types produce exactly one document; [CompositeRecord] produces none;
     * [ComprehensiveMeasureRecord] may produce up to four.
     */
    fun translateOne(
        record: HealthRecord,
        extractorId: String = "unknown"
    ): List<JsonObject> {
        if (record is CompositeRecord) return emptyList()
        if (record is ComprehensiveMeasureRecord) return decomposeComprehensive(record, extractorId)

        val data = buildData(record) ?: return emptyList()
        return listOf(envelope(record, extractorId, metricName(record.metricType), data))
    }

    // ── Envelope builder ────────────────────────────────────────

    private fun envelope(
        record: HealthRecord,
        extractorId: String,
        metric: String,
        data: JsonObject
    ): JsonObject = JsonObject().apply {
        addProperty("id", record.recordId)
        if (record.userId.isNotBlank()) addProperty("userId", record.userId)
        addProperty("timestampMs", isoToMs(record.collectionTime))
        addProperty("metric", metric)
        add("source", JsonObject().apply {
            addProperty("mac", record.deviceMac)
            addProperty("model", record.deviceModel)
            addProperty("extractor", extractorId)
        })
        add("data", data)
    }

    // ── Per-metric data builders ────────────────────────────────

    private fun buildData(record: HealthRecord): JsonObject? = when (record) {
        is HeartRateRecord -> json("bpm" to record.heartRate)
        is BloodOxygenRecord -> json("spo2Percent" to record.spo2)
        is BloodPressureRecord -> json(
            "systolicMmHg" to record.systolic,
            "diastolicMmHg" to record.diastolic
        )
        is BloodSugarRecord -> json("mmolPerL" to record.bloodSugar)
        is HrvRecord -> json("ms" to record.hrv)
        is TemperatureRecord -> json("celsius" to record.temperature)
        is BreathingRateRecord -> json("breathsPerMin" to record.breathingRate)

        is SleepRecord -> JsonObject().apply {
            addProperty("startTimeMs", isoToMs(record.startTime))
            addProperty("endTimeMs", isoToMs(record.endTime))
            addProperty("totalMin", record.sleepDurationMinutes)
            addProperty("deepMin", record.deepSleepMinutes)
            addProperty("lightMin", record.lightSleepMinutes)
            addProperty("remMin", record.remMinutes)
            addProperty("wakeMin", record.wakeMinutes)
            addProperty("wakeCount", record.wakeCount)
            addProperty("deepCount", record.deepSleepCount)
            addProperty("lightCount", record.lightSleepCount)
            add("phases", JsonArray().apply {
                record.phases.forEach { p ->
                    add(JsonObject().apply {
                        addProperty("startTimeMs", isoToMs(p.startTimestamp))
                        addProperty("type", p.sleepTypeLabel.lowercase())
                        addProperty("durationSec", p.durationSeconds)
                    })
                }
            })
        }

        is SportRecord -> json(
            "startTimeMs" to isoToMs(record.startTime),
            "endTimeMs" to isoToMs(record.endTime),
            "durationSec" to record.exerciseDurationSeconds,
            "steps" to record.steps,
            "distanceMeters" to record.distance,
            "caloriesKcal" to record.calories,
            "sportType" to record.sportType
        )

        is SportModeRecord -> JsonObject().apply {
            addProperty("startTimeMs", isoToMs(record.startTime))
            addProperty("endTimeMs", isoToMs(record.endTime))
            addProperty("durationSec", record.sportDurationSeconds)
            addProperty("steps", record.steps)
            addProperty("distanceMeters", record.distance)
            addProperty("caloriesKcal", record.calories)
            addProperty("sportType", record.sportType)
            addProperty("sportMode", record.sportMode)
            addProperty("startedByDevice", record.startMethod == 0)
            addProperty("avgBpm", record.sportHeartRate)
            addProperty("minBpm", record.minHeartRate)
            addProperty("maxBpm", record.maxHeartRate)
            if (record.gpsLatitude != 0.0 || record.gpsLongitude != 0.0) {
                add("gps", json("lat" to record.gpsLatitude, "lon" to record.gpsLongitude))
            }
        }

        is EcgRecord -> JsonObject().apply {
            addProperty("bpm", record.heartRate)
            addProperty("hrvMs", record.hrv)
            addProperty("systolicMmHg", record.systolic)
            addProperty("diastolicMmHg", record.diastolic)
            add("samples", JsonArray().apply { record.rawSamples.forEach { add(it) } })
            record.diagnosis?.let { d ->
                add("diagnosis", json(
                    "qrsType" to d.qrsType,
                    "aFibDetected" to (d.afFlag == 1),
                    "isNormal" to d.isNormal
                ))
            }
        }

        is EcgVoltageRecord -> JsonObject().apply {
            addProperty("bpm", record.heartRate)
            addProperty("hrvMs", record.hrv)
            addProperty("systolicMmHg", record.systolic)
            addProperty("diastolicMmHg", record.diastolic)
            add("voltageSamples", JsonArray().apply { record.voltageSamples.forEach { add(it) } })
            record.diagnosis?.let { d ->
                add("diagnosis", json(
                    "qrsType" to d.qrsType,
                    "aFibDetected" to (d.afFlag == 1),
                    "isNormal" to d.isNormal
                ))
            }
        }

        is BodyDataRecord -> json(
            "loadIndex" to record.loadIndex,
            "hrvMs" to record.hrv,
            "stressIndex" to record.pressureIndex,
            "bodyIndex" to record.bodyIndex,
            "sympatheticIndex" to record.sympatheticIndex,
            "sdnnMs" to record.sdnn,
            "vo2MaxMlKgMin" to record.maximalOxygenIntake
        )

        is CompositeRecord -> null // handled upstream
        else -> null
    }

    // ── Comprehensive decomposition ─────────────────────────────

    private fun decomposeComprehensive(
        record: ComprehensiveMeasureRecord,
        extractorId: String
    ): List<JsonObject> {
        val out = mutableListOf<JsonObject>()

        if (record.bloodSugar > 0.0) {
            out += envelope(record, extractorId, "blood_sugar",
                json("mmolPerL" to record.bloodSugar, "precise" to (record.bloodSugarModel == 1)))
        }
        if (record.uricAcid > 0) {
            out += envelope(record, extractorId, "uric_acid",
                json("umolPerL" to record.uricAcid, "precise" to (record.uricAcidModel == 1)))
        }
        if (record.bloodKetone > 0.0) {
            out += envelope(record, extractorId, "blood_ketone",
                json("mmolPerL" to record.bloodKetone, "precise" to (record.bloodKetoneModel == 1)))
        }
        val hasLipids = record.cholesterol > 0 || record.hdlCholesterol > 0 ||
                record.ldlCholesterol > 0 || record.triglyceride > 0
        if (hasLipids) {
            out += envelope(record, extractorId, "lipid_panel", json(
                "cholesterolMmolL" to record.cholesterol,
                "hdlMmolL" to record.hdlCholesterol,
                "ldlMmolL" to record.ldlCholesterol,
                "triglycerideMmolL" to record.triglyceride,
                "precise" to (record.bloodFatModel == 1)
            ))
        }

        return out
    }

    // ── Helpers ──────────────────────────────────────────────────

    private fun metricName(type: HealthMetricType): String = type.name.lowercase()

    private fun isoToMs(iso: String): Long =
        try { ISO_FMT.parse(iso)?.time ?: 0L } catch (_: Exception) { 0L }

    /** Shorthand for building a JsonObject from key-value pairs. */
    private fun json(vararg pairs: Pair<String, Any?>): JsonObject = JsonObject().apply {
        for ((k, v) in pairs) when (v) {
            is Number -> addProperty(k, v)
            is Boolean -> addProperty(k, v)
            is String -> addProperty(k, v)
            null -> {}
        }
    }
}

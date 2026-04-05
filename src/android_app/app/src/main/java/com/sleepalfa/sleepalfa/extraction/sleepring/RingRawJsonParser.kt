package com.sleepalfa.sleepalfa.extraction.sleepring

import com.sleepalfa.sleepalfa.extraction.models.*
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Parses the raw ring export JSON (produced by [RingBleDataExtractor.extractAllHistory]'s
 * legacy format) back into [HealthRecord] objects.
 *
 * This is the ring-specific "raw → HealthRecord" step.  The output can then be fed
 * into [com.sleepalfa.sleepalfa.extraction.HealthRecordTranslator] for a clean,
 * device-agnostic format — enabling an offline re-processing pipeline:
 *
 * ```
 * Raw ring JSON  →  RingRawJsonParser  →  List<HealthRecord>  →  HealthRecordTranslator  →  Clean JSON
 * ```
 *
 * For other devices, an equivalent parser would be written (e.g. `FitbitRawJsonParser`)
 * while the translator remains unchanged.
 */
object RingRawJsonParser {

    private val ISO_FMT = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).apply {
        timeZone = java.util.TimeZone.getTimeZone("UTC")
    }

    /**
     * Parse a raw ring export JSON string into health records.
     *
     * @param rawJson     Full JSON string from a `ring_data_*.json` export file
     * @param deviceMac   MAC address to attach (not present in the raw JSON)
     * @param deviceModel Model name to attach
     */
    fun parse(
        rawJson: String,
        deviceMac: String = "unknown",
        deviceModel: String = "YCBT Ring"
    ): List<HealthRecord> {
        val root = JSONObject(rawJson)
        val records = mutableListOf<HealthRecord>()

        section(root, "sport")?.let { records += parseSport(it, deviceMac, deviceModel) }
        section(root, "sleep")?.let { records += parseSleep(it, deviceMac, deviceModel) }
        section(root, "heart_rate")?.let { records += parseHeartRate(it, deviceMac, deviceModel) }
        section(root, "blood_pressure")?.let { records += parseBloodPressure(it, deviceMac, deviceModel) }
        section(root, "composite")?.let { records += parseComposite(it, deviceMac, deviceModel) }
        section(root, "comprehensive")?.let { records += parseComprehensive(it, deviceMac, deviceModel) }
        section(root, "body_data")?.let { records += parseBodyData(it, deviceMac, deviceModel) }

        return records.sortedByDescending { it.collectionTime }
    }

    // ── Section dispatch ────────────────────────────────────────

    /** Returns the "data" JSONArray from a section, or null if missing/errored. */
    private fun section(root: JSONObject, key: String): JSONArray? {
        val obj = root.optJSONObject(key) ?: return null
        if (obj.has("error")) return null
        return obj.optJSONArray("data")
    }

    // ── Sport ───────────────────────────────────────────────────

    private fun parseSport(data: JSONArray, mac: String, model: String): List<HealthRecord> =
        (0 until data.length()).mapNotNull { i ->
            val o = data.optJSONObject(i) ?: return@mapNotNull null
            val start = o.optLong("sportStartTime", 0L)
            if (start == 0L) return@mapNotNull null
            val end = o.optLong("sportEndTime", 0L)
            SportRecord(
                recordId = genId(), collectionTime = fmtMs(start), userId = "",
                deviceMac = mac, deviceModel = model, sportType = 0,
                steps = o.optInt("sportStep", 0),
                distance = o.optInt("sportDistance", 0),
                calories = o.optDouble("sportCalorie", 0.0),
                startTime = fmtMs(start), endTime = fmtMs(end),
                exerciseDurationSeconds = if (end > start) ((end - start) / 1000).toInt() else 0
            )
        }

    // ── Sleep ───────────────────────────────────────────────────

    private fun parseSleep(data: JSONArray, mac: String, model: String): List<HealthRecord> =
        (0 until data.length()).mapNotNull { i ->
            val o = data.optJSONObject(i) ?: return@mapNotNull null
            val start = o.optLong("startTime", 0L)
            if (start == 0L) return@mapNotNull null
            val end = o.optLong("endTime", 0L)
            val deepSec = o.optInt("deepSleepTotal", 0)
            val lightSec = o.optInt("lightSleepTotal", 0)
            val remSec = o.optInt("rapidEyeMovementTotal", 0)
            val wakeSec = o.optInt("wakeDuration", 0)
            val deepCount = o.optInt("deepSleepCount", 0)

            val phasesArr = o.optJSONArray("sleepData")
            val phases = if (phasesArr != null) {
                (0 until phasesArr.length()).mapNotNull { j ->
                    val p = phasesArr.optJSONObject(j) ?: return@mapNotNull null
                    val rawType = p.optInt("sleepType", 0)
                    val mapped = when (rawType) {
                        0xF1 -> 2; 0xF2 -> 1; 0xF3 -> 3; 0xF4 -> 4; 0xF5 -> 1
                        else -> rawType
                    }
                    SleepPhase(
                        startTimestamp = fmtMs(p.optLong("sleepStartTime", 0L)),
                        sleepType = mapped,
                        durationSeconds = p.optInt("sleepLen", 0)
                    )
                }
            } else emptyList()

            SleepRecord(
                recordId = genId(), collectionTime = fmtMs(start), userId = "",
                deviceMac = mac, deviceModel = model,
                startTime = fmtMs(start), endTime = fmtMs(end),
                sleepDurationMinutes = (deepSec + lightSec + remSec) / 60,
                deepSleepMinutes = deepSec / 60,
                deepSleepCount = if (deepCount == 65535) 0 else deepCount,
                lightSleepMinutes = lightSec / 60,
                lightSleepCount = 0,
                wakeMinutes = wakeSec / 60,
                wakeCount = o.optInt("wakeCount", 0),
                remMinutes = remSec / 60,
                phases = phases
            )
        }

    // ── Heart Rate ──────────────────────────────────────────────

    private fun parseHeartRate(data: JSONArray, mac: String, model: String): List<HealthRecord> =
        (0 until data.length()).mapNotNull { i ->
            val o = data.optJSONObject(i) ?: return@mapNotNull null
            val ts = o.optLong("heartStartTime", 0L)
            val bpm = o.optInt("heartValue", 0)
            if (ts == 0L || bpm <= 0) return@mapNotNull null
            HeartRateRecord(
                recordId = genId(), collectionTime = fmtMs(ts), userId = "",
                deviceMac = mac, deviceModel = model, heartRate = bpm
            )
        }

    // ── Blood Pressure ──────────────────────────────────────────

    private fun parseBloodPressure(data: JSONArray, mac: String, model: String): List<HealthRecord> =
        (0 until data.length()).mapNotNull { i ->
            val o = data.optJSONObject(i) ?: return@mapNotNull null
            val ts = o.optLong("bloodStartTime", 0L)
            val sbp = o.optInt("bloodSBP", 0)
            val dbp = o.optInt("bloodDBP", 0)
            if (ts == 0L || (sbp <= 0 && dbp <= 0)) return@mapNotNull null
            BloodPressureRecord(
                recordId = genId(), collectionTime = fmtMs(ts), userId = "",
                deviceMac = mac, deviceModel = model, systolic = sbp, diastolic = dbp
            )
        }

    // ── Composite (fans out into individual typed records) ──────

    private fun parseComposite(data: JSONArray, mac: String, model: String): List<HealthRecord> {
        val records = mutableListOf<HealthRecord>()
        for (i in 0 until data.length()) {
            val o = data.optJSONObject(i) ?: continue
            val ts = o.optLong("startTime", 0L)
            if (ts == 0L) continue
            val time = fmtMs(ts)

            val hr   = o.optInt("heartValue", 0)
            val spo2 = o.optInt("OOValue", 0)
            val resp = o.optInt("respiratoryRateValue", 0)
            val hrv  = o.optInt("hrvValue", 0)
            val tmpI = o.optInt("tempIntValue", 0)
            val tmpF = o.optInt("tempFloatValue", 0)
            val sbp  = o.optInt("SBPValue", 0)
            val dbp  = o.optInt("DBPValue", 0)
            val sugar = o.optInt("bloodSugarValue", 0)

            if (hr > 0)   records += HeartRateRecord(genId(), time, "", mac, model, hr)
            if (spo2 > 0) records += BloodOxygenRecord(genId(), time, "", mac, model, spo2)
            if (resp > 0) records += BreathingRateRecord(genId(), time, "", mac, model, resp)
            if (hrv > 0)  records += HrvRecord(genId(), time, "", mac, model, hrv)
            val temp = combine(tmpI, tmpF)
            if (temp > 0.0) records += TemperatureRecord(genId(), time, "", mac, model, temp)
            if (sbp > 0 && dbp > 0) records += BloodPressureRecord(genId(), time, "", mac, model, sbp, dbp)
            if (sugar > 0) records += BloodSugarRecord(genId(), time, "", mac, model, sugar.toDouble())
        }
        return records
    }

    // ── Comprehensive ───────────────────────────────────────────

    private fun parseComprehensive(data: JSONArray, mac: String, model: String): List<HealthRecord> =
        (0 until data.length()).mapNotNull { i ->
            val o = data.optJSONObject(i) ?: return@mapNotNull null
            val ts = o.optLong("time", 0L)
            if (ts == 0L) return@mapNotNull null
            ComprehensiveMeasureRecord(
                recordId = genId(), collectionTime = fmtMs(ts), userId = "",
                deviceMac = mac, deviceModel = model,
                bloodSugarModel = o.optInt("bloodSugarModel", 0),
                bloodSugar = combine(o.optInt("bloodSugarInteger", 0), o.optInt("bloodSugarFloat", 0)),
                uricAcidModel = o.optInt("uricAcidModel", 0),
                uricAcid = o.optInt("uricAcid", 0),
                bloodKetoneModel = o.optInt("bloodKetoneModel", 0),
                bloodKetone = combine(o.optInt("bloodKetoneInteger", 0), o.optInt("bloodKetoneFloat", 0)),
                bloodFatModel = o.optInt("bloodFatModel", 0),
                cholesterol = combine(o.optInt("cholesterolInteger", 0), o.optInt("cholesterolFloat", 0)),
                hdlCholesterol = combine(o.optInt("highLipoproteinCholesterolInteger", 0), o.optInt("highLipoproteinCholesterolFloat", 0)),
                ldlCholesterol = combine(o.optInt("lowLipoproteinCholesterolInteger", 0), o.optInt("lowLipoproteinCholesterolFloat", 0)),
                triglyceride = combine(o.optInt("triglycerideCholesterolInteger", 0), o.optInt("triglycerideCholesterolFloat", 0))
            )
        }

    // ── Body Data ───────────────────────────────────────────────

    private fun parseBodyData(data: JSONArray, mac: String, model: String): List<HealthRecord> =
        (0 until data.length()).mapNotNull { i ->
            val o = data.optJSONObject(i) ?: return@mapNotNull null
            val ts = o.optLong("time", 0L)
            if (ts == 0L) return@mapNotNull null
            BodyDataRecord(
                recordId = genId(), collectionTime = fmtMs(ts), userId = "",
                deviceMac = mac, deviceModel = model,
                loadIndex = combine(o.optInt("loadIndexInteger", 0), o.optInt("loadIndexFloat", 0)),
                hrv = combine(o.optInt("hrvInteger", 0), o.optInt("hrvFloat", 0)),
                pressureIndex = combine(o.optInt("pressureInteger", 0), o.optInt("pressureFloat", 0)),
                bodyIndex = combine(o.optInt("bodyInteger", 0), o.optInt("bodyFloat", 0)),
                sympatheticIndex = combine(o.optInt("sympatheticInteger", 0), o.optInt("sympatheticFloat", 0)),
                sdnn = o.optInt("sdn", 0),
                maximalOxygenIntake = o.optInt("maximalOxygenIntake", 0)
            )
        }

    // ── Helpers ──────────────────────────────────────────────────

    private fun combine(intPart: Int, floatPart: Int): Double =
        if (intPart == 0 && floatPart == 0) 0.0 else intPart + floatPart / 10.0

    private fun fmtMs(epochMs: Long): String {
        val ms = if (epochMs > 1_000_000_000_000L) epochMs else epochMs * 1000
        return ISO_FMT.format(Date(ms))
    }

    private fun genId(): String = UUID.randomUUID().toString().take(12)
}

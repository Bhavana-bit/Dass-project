package com.sleepalfa.sleepalfa.extraction.sleepring

import com.sleepalfa.sleepalfa.extraction.models.*
import org.json.JSONArray
import org.json.JSONObject

/**
 * Maps raw Yucheng API JSON objects into the unified [HealthRecord] model hierarchy.
 *
 * Each `parse*` function takes a single [JSONObject] representing one record
 * from the API response array and returns the corresponding data class.
 *
 * Pure Kotlin + org.json — no Android-specific imports.
 */
internal object SleepRingRecordMapper {

    // ── Common field extraction ─────────────────────────────────

    private fun JSONObject.commonUserId() = optString("userId", "")
    private fun JSONObject.commonTime() = optString("collectionTime", "")
    private fun JSONObject.commonMac() = optString("deviceMac", "")
    private fun JSONObject.commonModel() = optString("deviceModel", "")

    // ── Heart rate ──────────────────────────────────────────────

    fun parseHeartRate(json: JSONObject): HeartRateRecord = HeartRateRecord(
        recordId = json.optString("hrId", ""),
        collectionTime = json.commonTime(),
        userId = json.commonUserId(),
        deviceMac = json.commonMac(),
        deviceModel = json.commonModel(),
        heartRate = json.optInt("hr", 0)
    )

    // ── Blood oxygen ────────────────────────────────────────────

    fun parseBloodOxygen(json: JSONObject): BloodOxygenRecord = BloodOxygenRecord(
        recordId = json.optString("boId", ""),
        collectionTime = json.commonTime(),
        userId = json.commonUserId(),
        deviceMac = json.commonMac(),
        deviceModel = json.commonModel(),
        spo2 = json.optInt("bo", 0)
    )

    // ── Blood pressure ──────────────────────────────────────────

    fun parseBloodPressure(json: JSONObject): BloodPressureRecord = BloodPressureRecord(
        recordId = json.optString("bpId", ""),
        collectionTime = json.commonTime(),
        userId = json.commonUserId(),
        deviceMac = json.commonMac(),
        deviceModel = json.commonModel(),
        systolic = json.optInt("sbp", 0),
        diastolic = json.optInt("dbp", 0)
    )

    // ── Blood sugar ─────────────────────────────────────────────

    fun parseBloodSugar(json: JSONObject): BloodSugarRecord = BloodSugarRecord(
        recordId = json.optString("bsId", ""),
        collectionTime = json.commonTime(),
        userId = json.commonUserId(),
        deviceMac = json.commonMac(),
        deviceModel = json.commonModel(),
        bloodSugar = json.optDouble("bs", 0.0)
    )

    // ── HRV ─────────────────────────────────────────────────────

    fun parseHrv(json: JSONObject): HrvRecord = HrvRecord(
        recordId = json.optString("hrvId", ""),
        collectionTime = json.commonTime(),
        userId = json.commonUserId(),
        deviceMac = json.commonMac(),
        deviceModel = json.commonModel(),
        hrv = json.optInt("hrv", 0)
    )

    // ── Sleep ───────────────────────────────────────────────────

    fun parseSleep(json: JSONObject): SleepRecord {
        val phasesRaw = json.optString("data", "[]")
        val phases = try {
            val arr = JSONArray(phasesRaw)
            (0 until arr.length()).map { i ->
                val p = arr.getJSONObject(i)
                SleepPhase(
                    startTimestamp = p.optString("stime", ""),
                    sleepType = p.optInt("sleepType", 0),
                    durationSeconds = p.optInt("sleepLong", 0)
                )
            }
        } catch (_: Exception) {
            emptyList()
        }

        return SleepRecord(
            recordId = json.optString("sleepId", ""),
            collectionTime = json.commonTime(),
            userId = json.commonUserId(),
            deviceMac = json.commonMac(),
            deviceModel = json.commonModel(),
            startTime = json.optString("startTime", ""),
            endTime = json.optString("endTime", ""),
            sleepDurationMinutes = json.optInt("sleepDuration", 0),
            deepSleepMinutes = json.optInt("deepSleepDuration", 0),
            deepSleepCount = json.optInt("deepSleepCount", 0),
            lightSleepMinutes = json.optInt("lightSleepDuration", 0),
            lightSleepCount = json.optInt("lightSleepCount", 0),
            wakeMinutes = json.optInt("wakeDuration", 0),
            wakeCount = json.optInt("wakeCount", 0),
            remMinutes = json.optInt("remDuration", 0),
            phases = phases
        )
    }

    // ── Sport ───────────────────────────────────────────────────

    fun parseSport(json: JSONObject): SportRecord = SportRecord(
        recordId = json.optString("sportId", ""),
        collectionTime = json.commonTime(),
        userId = json.commonUserId(),
        deviceMac = json.commonMac(),
        deviceModel = json.commonModel(),
        sportType = json.optInt("sportType", 0),
        steps = json.optInt("step", 0),
        distance = json.optInt("distance", 0),
        calories = json.optDouble("heat", 0.0),
        startTime = json.optString("startTime", ""),
        endTime = json.optString("endTime", ""),
        exerciseDurationSeconds = json.optInt("exerciseDuration", 0)
    )

    // ── Temperature ─────────────────────────────────────────────

    fun parseTemperature(json: JSONObject): TemperatureRecord = TemperatureRecord(
        recordId = json.optString("tempId", ""),
        collectionTime = json.commonTime(),
        userId = json.commonUserId(),
        deviceMac = json.commonMac(),
        deviceModel = json.commonModel(),
        temperature = json.optDouble("temp", 0.0)
    )

    // ── Breathing rate ──────────────────────────────────────────

    fun parseBreathingRate(json: JSONObject): BreathingRateRecord = BreathingRateRecord(
        recordId = json.optString("brId", ""),
        collectionTime = json.commonTime(),
        userId = json.commonUserId(),
        deviceMac = json.commonMac(),
        deviceModel = json.commonModel(),
        breathingRate = json.optInt("br", 0)
    )

    // ── ECG (raw samples) ───────────────────────────────────────

    fun parseEcg(json: JSONObject): EcgRecord {
        val diagnosis = parseDiagnosis(json.optString("diagnosisResults", ""))
        val samples = parseIntList(json.optString("data", ""))

        return EcgRecord(
            recordId = json.optString("ecgId", ""),
            collectionTime = json.commonTime(),
            userId = json.commonUserId(),
            deviceMac = json.commonMac(),
            deviceModel = json.commonModel(),
            heartRate = json.optInt("hr", 0),
            hrv = json.optInt("hrv", 0),
            systolic = json.optInt("sbp", 0),
            diastolic = json.optInt("dbp", 0),
            age = json.optInt("testedPersonAge", 0),
            sex = json.optInt("testedPersonSex", 0),
            diagnosis = diagnosis,
            rawSamples = samples
        )
    }

    // ── ECG voltage ─────────────────────────────────────────────

    fun parseEcgVoltage(json: JSONObject): EcgVoltageRecord {
        val diagnosis = parseDiagnosis(json.optString("diagnosisResults", ""))
        val samples = parseIntList(json.optString("voltageData", ""))

        return EcgVoltageRecord(
            recordId = json.optString("ecgId", ""),
            collectionTime = json.commonTime(),
            userId = json.commonUserId(),
            deviceMac = json.commonMac(),
            deviceModel = json.commonModel(),
            heartRate = json.optInt("hr", 0),
            hrv = json.optInt("hrv", 0),
            systolic = json.optInt("sbp", 0),
            diastolic = json.optInt("dbp", 0),
            age = json.optInt("testedPersonAge", 0),
            sex = json.optInt("testedPersonSex", 0),
            diagnosis = diagnosis,
            voltageSamples = samples
        )
    }

    // ── Device / user metadata ──────────────────────────────────

    fun parseDeviceInfo(json: JSONObject): DeviceInfo = DeviceInfo(
        deviceId = json.optString("deviceId", ""),
        modelId = json.optString("modelId", ""),
        mac = json.optString("mac", ""),
        registerTime = json.optString("registerTime", ""),
        boundUserId = if (json.has("bindUser")) json.optString("bindUser") else null,
        boundTime = if (json.has("bindTime")) json.optString("bindTime") else null
    )

    fun parseDeviceModelInfo(json: JSONObject): DeviceModelInfo = DeviceModelInfo(
        deviceModelId = json.optString("deviceModelId", ""),
        modelName = json.optString("modelName", ""),
        deviceName = json.optString("deviceName", ""),
        deviceCount = json.optInt("deviceCount", 0),
        activateDeviceCount = json.optInt("activateDeviceCount", 0)
    )

    fun parseUserInfo(json: JSONObject): UserInfo = UserInfo(
        userId = json.optString("userId", ""),
        userName = json.optString("userName", ""),
        registerTime = json.optString("registerTime", ""),
        nickName = if (json.has("nickName")) json.optString("nickName") else null,
        sex = if (json.has("sex")) json.optInt("sex") else null,
        birthday = if (json.has("birthday")) json.optString("birthday") else null,
        height = if (json.has("height")) json.optInt("height") else null,
        weightGrams = if (json.has("weight")) json.optInt("weight") else null,
        phone = if (json.has("phone")) json.optString("phone") else null,
        email = if (json.has("email")) json.optString("email") else null
    )

    // ── Internal helpers ────────────────────────────────────────

    private fun parseDiagnosis(raw: String): EcgDiagnosis? {
        if (raw.isBlank()) return null
        return try {
            val obj = JSONObject(raw)
            EcgDiagnosis(
                qrsType = obj.optInt("qrstype", 0),
                afFlag = obj.optInt("afflag", 0)
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun parseIntList(raw: String): List<Int> {
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { arr.getInt(it) }
        } catch (_: Exception) {
            // Might be comma-separated instead of JSON array
            raw.split(",")
                .mapNotNull { it.trim().toIntOrNull() }
        }
    }
}

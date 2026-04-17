package com.sleepalfa.sleepalfa.extraction.sleepring

import com.sleepalfa.sleepalfa.extraction.models.BloodOxygenRecord
import com.sleepalfa.sleepalfa.extraction.models.BloodPressureRecord
import com.sleepalfa.sleepalfa.extraction.models.BloodSugarRecord
import com.sleepalfa.sleepalfa.extraction.models.BodyDataRecord
import com.sleepalfa.sleepalfa.extraction.models.BreathingRateRecord
import com.sleepalfa.sleepalfa.extraction.models.ComprehensiveMeasureRecord
import com.sleepalfa.sleepalfa.extraction.models.CompositeRecord
import com.sleepalfa.sleepalfa.extraction.models.HealthMetricType
import com.sleepalfa.sleepalfa.extraction.models.HealthRecord
import com.sleepalfa.sleepalfa.extraction.models.HeartRateRecord
import com.sleepalfa.sleepalfa.extraction.models.HrvRecord
import com.sleepalfa.sleepalfa.extraction.models.SleepPhase
import com.sleepalfa.sleepalfa.extraction.models.SleepRecord
import com.sleepalfa.sleepalfa.extraction.models.SportModeRecord
import com.sleepalfa.sleepalfa.extraction.models.SportRecord
import com.sleepalfa.sleepalfa.extraction.models.TemperatureRecord
import com.yucheng.ycbtsdk.Constants

/** Context required by every parser (provenance fields stamped on records). */
internal data class ParserContext(val deviceMac: String, val deviceModel: String)

/**
 * Strategy: convert a single SDK history payload into a list of domain
 * [HealthRecord]s.  One implementation per SDK history data type.
 *
 * Keeping parsers behind this interface lets [RingBleDataExtractor] stay
 * open to new metrics without being modified (OCP): a new metric means a
 * new parser class registered in [SdkHistoryParsers.ALL].
 */
internal interface SdkHistoryParser {
    /** The `Constants.DATATYPE.*` value this parser expects. */
    val dataType: Int
    /** Human-readable label used in progress log lines. */
    val label: String
    /** The metric types this parser can emit (empty = any). */
    val metrics: Set<HealthMetricType>

    fun parse(sdkData: HashMap<*, *>, ctx: ParserContext): List<HealthRecord>
}

internal object SdkHistoryParsers {

    /** Canonical list of every parser we ship.  Add new metrics here. */
    val ALL: List<SdkHistoryParser> = listOf(
        SportHistoryParser(),
        SleepHistoryParser(),
        HeartRateHistoryParser(),
        BloodPressureHistoryParser(),
        CompositeHistoryParser(),
        ComprehensiveHistoryParser(),
        BodyDataHistoryParser(),
        SportModeHistoryParser()
    )

    /** Fast lookup by metric for [RingBleDataExtractor.extractRecords]. */
    fun forMetric(metric: HealthMetricType): SdkHistoryParser? =
        ALL.firstOrNull { metric in it.metrics }
}

// ──────────────────────────────────────────────────────────────────
// Concrete parsers – each one is responsible for exactly one shape
// of SDK payload.  They rely on SdkValueCoercions for primitive work.
// ──────────────────────────────────────────────────────────────────

private object SleepTypeCode {
    const val DEEP = 0xF1
    const val LIGHT = 0xF2
    const val REM = 0xF3
    const val AWAKE = 0xF4
    const val NAP = 0xF5
}

internal class SportHistoryParser : SdkHistoryParser {
    override val dataType = Constants.DATATYPE.Health_HistorySport
    override val label = "Sport (steps/cal/dist)"
    override val metrics = setOf(HealthMetricType.SPORT)

    override fun parse(sdkData: HashMap<*, *>, ctx: ParserContext): List<HealthRecord> {
        val entries = sdkData["data"] as? List<*> ?: return emptyList()
        return entries.mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            val start = SdkValueCoercions.toLong(map["sportStartTime"]) ?: return@mapNotNull null
            val end = SdkValueCoercions.toLong(map["sportEndTime"]) ?: 0L
            SportRecord(
                recordId = SdkValueCoercions.generateId(),
                collectionTime = SdkValueCoercions.formatTimestamp(start),
                userId = "",
                deviceMac = ctx.deviceMac,
                deviceModel = ctx.deviceModel,
                sportType = 0,
                steps = SdkValueCoercions.toInt(map["sportStep"]) ?: 0,
                distance = SdkValueCoercions.toInt(map["sportDistance"]) ?: 0,
                calories = (SdkValueCoercions.toInt(map["sportCalorie"]) ?: 0).toDouble(),
                startTime = SdkValueCoercions.formatTimestamp(start),
                endTime = SdkValueCoercions.formatTimestamp(end),
                exerciseDurationSeconds =
                    if (end > start) ((end - start) / 1000).toInt() else 0
            )
        }
    }
}

internal class SleepHistoryParser : SdkHistoryParser {
    override val dataType = Constants.DATATYPE.Health_HistorySleep
    override val label = "Sleep"
    override val metrics = setOf(HealthMetricType.SLEEP)

    override fun parse(sdkData: HashMap<*, *>, ctx: ParserContext): List<HealthRecord> {
        val sessions = SdkValueCoercions.flattenDataList(sdkData["data"])
        return sessions.mapNotNull { parseSession(it, ctx) }
    }

    private fun parseSession(map: Map<*, *>, ctx: ParserContext): SleepRecord? {
        val start = SdkValueCoercions.toLong(map["startTime"]) ?: return null
        val end = SdkValueCoercions.toLong(map["endTime"]) ?: 0L
        val deepSec = SdkValueCoercions.toInt(map["deepSleepTotal"]) ?: 0
        val lightSec = SdkValueCoercions.toInt(map["lightSleepTotal"]) ?: 0
        val remSec = SdkValueCoercions.toInt(map["rapidEyeMovementTotal"]) ?: 0
        val wakeDuration = SdkValueCoercions.toInt(map["wakeDuration"]) ?: 0
        val wakeCount = SdkValueCoercions.toInt(map["wakeCount"]) ?: 0
        val rawDeepCount = SdkValueCoercions.toInt(map["deepSleepCount"]) ?: 0

        val phases = (map["sleepData"] as? List<*>)
            ?.mapNotNull { parsePhase(it as? Map<*, *> ?: return@mapNotNull null) }
            ?: emptyList()

        val totalMin = (deepSec + lightSec + remSec) / 60
        return SleepRecord(
            recordId = SdkValueCoercions.generateId(),
            collectionTime = SdkValueCoercions.formatTimestamp(start),
            userId = "",
            deviceMac = ctx.deviceMac,
            deviceModel = ctx.deviceModel,
            startTime = SdkValueCoercions.formatTimestamp(start),
            endTime = SdkValueCoercions.formatTimestamp(end),
            sleepDurationMinutes = totalMin,
            deepSleepMinutes = deepSec / 60,
            deepSleepCount = if (rawDeepCount == 65535) 0 else rawDeepCount,
            lightSleepMinutes = lightSec / 60,
            lightSleepCount = 0,
            wakeMinutes = wakeDuration / 60,
            wakeCount = wakeCount,
            remMinutes = remSec / 60,
            phases = phases
        )
    }

    private fun parsePhase(map: Map<*, *>): SleepPhase? {
        val sleepType = SdkValueCoercions.toInt(map["sleepType"]) ?: return null
        val phaseStart = SdkValueCoercions.toLong(map["sleepStartTime"]) ?: return null
        val duration = SdkValueCoercions.toInt(map["sleepLen"]) ?: 0
        // SDK codes 0xF1..0xF5 → internal codes: 1=Light, 2=Deep, 3=REM, 4=Awake.
        val mapped = when (sleepType) {
            SleepTypeCode.DEEP  -> 2
            SleepTypeCode.LIGHT -> 1
            SleepTypeCode.REM   -> 3
            SleepTypeCode.AWAKE -> 4
            SleepTypeCode.NAP   -> 1
            else                -> sleepType
        }
        return SleepPhase(
            startTimestamp = SdkValueCoercions.formatTimestamp(phaseStart),
            sleepType = mapped,
            durationSeconds = duration
        )
    }
}

internal class HeartRateHistoryParser : SdkHistoryParser {
    override val dataType = Constants.DATATYPE.Health_HistoryHeart
    override val label = "Heart Rate"
    override val metrics = setOf(HealthMetricType.HEART_RATE)

    override fun parse(sdkData: HashMap<*, *>, ctx: ParserContext): List<HealthRecord> {
        val entries = sdkData["data"] as? List<*> ?: return emptyList()
        return entries.mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            val ts = SdkValueCoercions.toLong(map["heartStartTime"]) ?: return@mapNotNull null
            val bpm = SdkValueCoercions.toInt(map["heartValue"]) ?: return@mapNotNull null
            if (bpm <= 0) return@mapNotNull null
            HeartRateRecord(
                recordId = SdkValueCoercions.generateId(),
                collectionTime = SdkValueCoercions.formatTimestamp(ts),
                userId = "",
                deviceMac = ctx.deviceMac,
                deviceModel = ctx.deviceModel,
                heartRate = bpm
            )
        }
    }
}

internal class BloodPressureHistoryParser : SdkHistoryParser {
    override val dataType = Constants.DATATYPE.Health_HistoryBlood
    override val label = "Blood Pressure"
    override val metrics = setOf(HealthMetricType.BLOOD_PRESSURE)

    override fun parse(sdkData: HashMap<*, *>, ctx: ParserContext): List<HealthRecord> {
        val entries = SdkValueCoercions.flattenDataList(sdkData["data"])
        return entries.mapNotNull { map ->
            val ts = SdkValueCoercions.toLong(map["bloodStartTime"]) ?: return@mapNotNull null
            val sbp = SdkValueCoercions.toInt(map["bloodSBP"]) ?: return@mapNotNull null
            val dbp = SdkValueCoercions.toInt(map["bloodDBP"]) ?: return@mapNotNull null
            if (sbp <= 0 && dbp <= 0) return@mapNotNull null
            BloodPressureRecord(
                recordId = SdkValueCoercions.generateId(),
                collectionTime = SdkValueCoercions.formatTimestamp(ts),
                userId = "",
                deviceMac = ctx.deviceMac,
                deviceModel = ctx.deviceModel,
                systolic = sbp,
                diastolic = dbp
            )
        }
    }
}

internal class CompositeHistoryParser : SdkHistoryParser {
    override val dataType = Constants.DATATYPE.Health_HistoryAll
    override val label = "Composite (SpO2/temp/HRV/…)"
    override val metrics = setOf(
        HealthMetricType.BLOOD_OXYGEN,
        HealthMetricType.TEMPERATURE,
        HealthMetricType.BREATHING_RATE,
        HealthMetricType.HRV,
        HealthMetricType.BLOOD_SUGAR,
        HealthMetricType.COMPOSITE
    )

    override fun parse(sdkData: HashMap<*, *>, ctx: ParserContext): List<HealthRecord> {
        val entries = SdkValueCoercions.flattenDataList(sdkData["data"])
        val out = mutableListOf<HealthRecord>()
        for (map in entries) {
            val ts = SdkValueCoercions.toLong(map["startTime"]) ?: continue
            val time = SdkValueCoercions.formatTimestamp(ts)
            val sample = CompositeSample(map, time, ctx)
            out.addAll(sample.derivedRecords())
            out.add(sample.compositeRecord())
        }
        return out
    }

    /** Per-row fields shared across the derivations below. */
    private class CompositeSample(
        map: Map<*, *>,
        private val time: String,
        private val ctx: ParserContext
    ) {
        val heartRate  = SdkValueCoercions.toInt(map["heartValue"]) ?: 0
        val spo2       = SdkValueCoercions.toInt(map["OOValue"]) ?: 0
        val respRate   = SdkValueCoercions.toInt(map["respiratoryRateValue"]) ?: 0
        val hrv        = SdkValueCoercions.toInt(map["hrvValue"]) ?: 0
        private val tempInt   = SdkValueCoercions.toInt(map["tempIntValue"]) ?: 0
        private val tempFloat = SdkValueCoercions.toInt(map["tempFloatValue"]) ?: 0
        val steps      = SdkValueCoercions.toInt(map["stepValue"]) ?: 0
        val sbp        = SdkValueCoercions.toInt(map["SBPValue"]) ?: 0
        val dbp        = SdkValueCoercions.toInt(map["DBPValue"]) ?: 0
        val cvrr       = SdkValueCoercions.toInt(map["cvrrValue"]) ?: 0
        private val bodyFatInt   = SdkValueCoercions.toInt(map["bodyFatIntValue"]) ?: 0
        private val bodyFatFloat = SdkValueCoercions.toInt(map["bodyFatFloatValue"]) ?: 0
        val bloodSugar = SdkValueCoercions.toInt(map["bloodSugarValue"]) ?: 0
        val temperature = SdkValueCoercions.combineIntFloat(tempInt, tempFloat)
        val bodyFat     = SdkValueCoercions.combineIntFloat(bodyFatInt, bodyFatFloat)

        fun derivedRecords(): List<HealthRecord> {
            val list = mutableListOf<HealthRecord>()
            if (heartRate > 0) list += HeartRateRecord(newId(), time, "", ctx.deviceMac, ctx.deviceModel, heartRate)
            if (spo2 > 0)      list += BloodOxygenRecord(newId(), time, "", ctx.deviceMac, ctx.deviceModel, spo2)
            if (respRate > 0)  list += BreathingRateRecord(newId(), time, "", ctx.deviceMac, ctx.deviceModel, respRate)
            if (hrv > 0)       list += HrvRecord(newId(), time, "", ctx.deviceMac, ctx.deviceModel, hrv)
            if (temperature > 0.0)
                list += TemperatureRecord(newId(), time, "", ctx.deviceMac, ctx.deviceModel, temperature)
            if (sbp > 0 && dbp > 0)
                list += BloodPressureRecord(newId(), time, "", ctx.deviceMac, ctx.deviceModel, sbp, dbp)
            if (bloodSugar > 0)
                list += BloodSugarRecord(newId(), time, "", ctx.deviceMac, ctx.deviceModel, bloodSugar.toDouble())
            return list
        }

        fun compositeRecord(): CompositeRecord = CompositeRecord(
            recordId = newId(), collectionTime = time, userId = "",
            deviceMac = ctx.deviceMac, deviceModel = ctx.deviceModel,
            steps = steps, heartRate = heartRate, diastolic = dbp, systolic = sbp,
            spo2 = spo2, respiratoryRate = respRate, hrv = hrv, cvrr = cvrr,
            temperature = temperature, bodyFat = bodyFat, bloodSugar = bloodSugar
        )

        private fun newId() = SdkValueCoercions.generateId()
    }
}

internal class ComprehensiveHistoryParser : SdkHistoryParser {
    override val dataType = Constants.DATATYPE.Health_HistoryComprehensiveMeasureData
    override val label = "Comprehensive (lipids/UA/ketones)"
    override val metrics = setOf(HealthMetricType.COMPREHENSIVE_MEASURE)

    override fun parse(sdkData: HashMap<*, *>, ctx: ParserContext): List<HealthRecord> {
        val entries = SdkValueCoercions.flattenDataList(sdkData["data"])
        return entries.mapNotNull { map ->
            val ts = SdkValueCoercions.toLong(map["time"]) ?: return@mapNotNull null
            ComprehensiveMeasureRecord(
                recordId = SdkValueCoercions.generateId(),
                collectionTime = SdkValueCoercions.formatTimestamp(ts),
                userId = "",
                deviceMac = ctx.deviceMac,
                deviceModel = ctx.deviceModel,
                bloodSugarModel = SdkValueCoercions.toInt(map["bloodSugarModel"]) ?: 0,
                bloodSugar = SdkValueCoercions.combineIntFloat(
                    SdkValueCoercions.toInt(map["bloodSugarInteger"]) ?: 0,
                    SdkValueCoercions.toInt(map["bloodSugarFloat"]) ?: 0
                ),
                uricAcidModel = SdkValueCoercions.toInt(map["uricAcidModel"]) ?: 0,
                uricAcid = SdkValueCoercions.toInt(map["uricAcid"]) ?: 0,
                bloodKetoneModel = SdkValueCoercions.toInt(map["bloodKetoneModel"]) ?: 0,
                bloodKetone = SdkValueCoercions.combineIntFloat(
                    SdkValueCoercions.toInt(map["bloodKetoneInteger"]) ?: 0,
                    SdkValueCoercions.toInt(map["bloodKetoneFloat"]) ?: 0
                ),
                bloodFatModel = SdkValueCoercions.toInt(map["bloodFatModel"]) ?: 0,
                cholesterol = SdkValueCoercions.combineIntFloat(
                    SdkValueCoercions.toInt(map["cholesterolInteger"]) ?: 0,
                    SdkValueCoercions.toInt(map["cholesterolFloat"]) ?: 0
                ),
                hdlCholesterol = SdkValueCoercions.combineIntFloat(
                    SdkValueCoercions.toInt(map["highLipoproteinCholesterolInteger"]) ?: 0,
                    SdkValueCoercions.toInt(map["highLipoproteinCholesterolFloat"]) ?: 0
                ),
                ldlCholesterol = SdkValueCoercions.combineIntFloat(
                    SdkValueCoercions.toInt(map["lowLipoproteinCholesterolInteger"]) ?: 0,
                    SdkValueCoercions.toInt(map["lowLipoproteinCholesterolFloat"]) ?: 0
                ),
                triglyceride = SdkValueCoercions.combineIntFloat(
                    SdkValueCoercions.toInt(map["triglycerideCholesterolInteger"]) ?: 0,
                    SdkValueCoercions.toInt(map["triglycerideCholesterolFloat"]) ?: 0
                )
            )
        }
    }
}

internal class SportModeHistoryParser : SdkHistoryParser {
    override val dataType = Constants.DATATYPE.Health_HistorySportMode
    override val label = "Sport Mode"
    override val metrics = setOf(HealthMetricType.SPORT_MODE)

    override fun parse(sdkData: HashMap<*, *>, ctx: ParserContext): List<HealthRecord> {
        val entries = SdkValueCoercions.flattenDataList(sdkData["data"])
        return entries.mapNotNull { map ->
            val start = SdkValueCoercions.toLong(map["startTime"]) ?: return@mapNotNull null
            val end = SdkValueCoercions.toLong(map["endTime"]) ?: 0L
            SportModeRecord(
                recordId = SdkValueCoercions.generateId(),
                collectionTime = SdkValueCoercions.formatTimestamp(start),
                userId = "",
                deviceMac = ctx.deviceMac,
                deviceModel = ctx.deviceModel,
                startTime = SdkValueCoercions.formatTimestamp(start),
                endTime = SdkValueCoercions.formatTimestamp(end),
                steps = SdkValueCoercions.toInt(map["sportSteps"]) ?: 0,
                distance = SdkValueCoercions.toInt(map["sportDistances"]) ?: 0,
                calories = SdkValueCoercions.toInt(map["sportCalories"]) ?: 0,
                sportMode = SdkValueCoercions.toInt(map["sportMode"]) ?: 0,
                startMethod = SdkValueCoercions.toInt(map["startMethod"]) ?: 0,
                sportHeartRate = SdkValueCoercions.toInt(map["sportHeartRate"]) ?: 0,
                sportDurationSeconds = SdkValueCoercions.toInt(map["sportTime"]) ?: 0,
                minHeartRate = SdkValueCoercions.toInt(map["minHeartRate"]) ?: 0,
                maxHeartRate = SdkValueCoercions.toInt(map["maxHeartRate"]) ?: 0,
                sportType = SdkValueCoercions.toInt(map["sportType"]) ?: 0,
                taskId = SdkValueCoercions.toInt(map["taskId"]) ?: 0,
                gpsLongitude = SdkValueCoercions.combineIntFloat(
                    SdkValueCoercions.toInt(map["gpsLongitudeInteger"]) ?: 0,
                    SdkValueCoercions.toInt(map["gpsLongitudeFloat"]) ?: 0
                ),
                gpsLatitude = SdkValueCoercions.combineIntFloat(
                    SdkValueCoercions.toInt(map["gpsLatitudeInteger"]) ?: 0,
                    SdkValueCoercions.toInt(map["gpsLatitudeFloat"]) ?: 0
                )
            )
        }
    }
}

internal class BodyDataHistoryParser : SdkHistoryParser {
    override val dataType = Constants.DATATYPE.Health_History_Body_Data
    override val label = "Body / Pressure / VO2max"
    override val metrics = setOf(HealthMetricType.BODY_DATA)

    override fun parse(sdkData: HashMap<*, *>, ctx: ParserContext): List<HealthRecord> {
        val entries = SdkValueCoercions.flattenDataList(sdkData["data"])
        return entries.mapNotNull { map ->
            val ts = SdkValueCoercions.toLong(map["time"]) ?: return@mapNotNull null
            BodyDataRecord(
                recordId = SdkValueCoercions.generateId(),
                collectionTime = SdkValueCoercions.formatTimestamp(ts),
                userId = "",
                deviceMac = ctx.deviceMac,
                deviceModel = ctx.deviceModel,
                loadIndex = SdkValueCoercions.combineIntFloat(
                    SdkValueCoercions.toInt(map["loadIndexInteger"]) ?: 0,
                    SdkValueCoercions.toInt(map["loadIndexFloat"]) ?: 0
                ),
                hrv = SdkValueCoercions.combineIntFloat(
                    SdkValueCoercions.toInt(map["hrvInteger"]) ?: 0,
                    SdkValueCoercions.toInt(map["hrvFloat"]) ?: 0
                ),
                pressureIndex = SdkValueCoercions.combineIntFloat(
                    SdkValueCoercions.toInt(map["pressureInteger"]) ?: 0,
                    SdkValueCoercions.toInt(map["pressureFloat"]) ?: 0
                ),
                bodyIndex = SdkValueCoercions.combineIntFloat(
                    SdkValueCoercions.toInt(map["bodyInteger"]) ?: 0,
                    SdkValueCoercions.toInt(map["bodyFloat"]) ?: 0
                ),
                sympatheticIndex = SdkValueCoercions.combineIntFloat(
                    SdkValueCoercions.toInt(map["sympatheticInteger"]) ?: 0,
                    SdkValueCoercions.toInt(map["sympatheticFloat"]) ?: 0
                ),
                sdnn = SdkValueCoercions.toInt(map["sdn"]) ?: 0,
                maximalOxygenIntake = SdkValueCoercions.toInt(map["maximalOxygenIntake"]) ?: 0
            )
        }
    }
}

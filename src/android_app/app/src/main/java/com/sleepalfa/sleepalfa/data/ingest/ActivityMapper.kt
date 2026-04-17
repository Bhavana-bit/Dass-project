package com.sleepalfa.sleepalfa.data.ingest

import com.sleepalfa.sleepalfa.extraction.models.BodyDataRecord
import com.sleepalfa.sleepalfa.extraction.models.CompositeRecord
import com.sleepalfa.sleepalfa.extraction.models.ComprehensiveMeasureRecord
import com.sleepalfa.sleepalfa.extraction.models.EcgRecord
import com.sleepalfa.sleepalfa.extraction.models.EcgVoltageRecord
import com.sleepalfa.sleepalfa.extraction.models.HealthRecord
import com.sleepalfa.sleepalfa.extraction.models.SportModeRecord
import com.sleepalfa.sleepalfa.extraction.models.SportRecord

/**
 * Writes activity-class metric fields onto a Firestore doc body. Separate
 * from [MetricFieldWriters] purely because biometrics and activity records
 * live in different collections and share no business logic.
 */
internal object ActivityMapper {

    fun writeFields(record: HealthRecord, out: MutableMap<String, Any?>) {
        when (record) {
            is SportRecord -> {
                out["steps"] = record.steps
                out["distance"] = record.distance
                out["calories"] = record.calories
                out["startTime"] = record.startTime
                out["endTime"] = record.endTime
                out["sportType"] = record.sportType
                out["exerciseDurationSeconds"] = record.exerciseDurationSeconds
            }
            is SportModeRecord -> {
                out["steps"] = record.steps
                out["distance"] = record.distance
                out["calories"] = record.calories
                out["startTime"] = record.startTime
                out["endTime"] = record.endTime
                out["sportMode"] = record.sportMode
                out["sportType"] = record.sportType
                out["sportDurationSeconds"] = record.sportDurationSeconds
                out["minHeartRate"] = record.minHeartRate
                out["maxHeartRate"] = record.maxHeartRate
                out["sportHeartRate"] = record.sportHeartRate
                out["gpsLatitude"] = record.gpsLatitude
                out["gpsLongitude"] = record.gpsLongitude
            }
            is EcgRecord -> {
                out["heartRate"] = record.heartRate
                out["hrv"] = record.hrv
                out["systolic"] = record.systolic
                out["diastolic"] = record.diastolic
                out["age"] = record.age
                out["sex"] = record.sex
                out["rawSamples"] = record.rawSamples
                record.diagnosis?.let {
                    out["diagnosis"] = mapOf("qrsType" to it.qrsType, "afFlag" to it.afFlag)
                }
            }
            is EcgVoltageRecord -> {
                out["heartRate"] = record.heartRate
                out["hrv"] = record.hrv
                out["voltageSamples"] = record.voltageSamples
            }
            is CompositeRecord -> {
                out["steps"] = record.steps
                out["heartRate"] = record.heartRate
                out["systolic"] = record.systolic
                out["diastolic"] = record.diastolic
                out["spo2"] = record.spo2
                out["respiratoryRate"] = record.respiratoryRate
                out["hrv"] = record.hrv
                out["temperature"] = record.temperature
                out["bloodSugar"] = record.bloodSugar
                out["bodyFat"] = record.bodyFat
            }
            is ComprehensiveMeasureRecord -> {
                out["bloodSugar"] = record.bloodSugar
                out["uricAcid"] = record.uricAcid
                out["bloodKetone"] = record.bloodKetone
                out["cholesterol"] = record.cholesterol
                out["hdlCholesterol"] = record.hdlCholesterol
                out["ldlCholesterol"] = record.ldlCholesterol
                out["triglyceride"] = record.triglyceride
            }
            is BodyDataRecord -> {
                out["loadIndex"] = record.loadIndex
                out["hrv"] = record.hrv
                out["pressureIndex"] = record.pressureIndex
                out["bodyIndex"] = record.bodyIndex
                out["sympatheticIndex"] = record.sympatheticIndex
                out["sdnn"] = record.sdnn
                out["maximalOxygenIntake"] = record.maximalOxygenIntake
            }
            else -> { /* base envelope only */ }
        }
    }
}

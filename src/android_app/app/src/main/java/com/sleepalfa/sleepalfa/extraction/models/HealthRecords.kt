package com.sleepalfa.sleepalfa.extraction.models

// ──────────────────────────────────────────────
// Concrete health-record data classes.
// Pure Kotlin – no Android dependencies.
// ──────────────────────────────────────────────

/** Heart rate reading (bpm). */
data class HeartRateRecord(
    override val recordId: String,
    override val collectionTime: String,
    override val userId: String,
    override val deviceMac: String,
    override val deviceModel: String,
    val heartRate: Int
) : HealthRecord {
    override val metricType = HealthMetricType.HEART_RATE
}

/** Blood oxygen (SpO2) reading (percentage). */
data class BloodOxygenRecord(
    override val recordId: String,
    override val collectionTime: String,
    override val userId: String,
    override val deviceMac: String,
    override val deviceModel: String,
    val spo2: Int
) : HealthRecord {
    override val metricType = HealthMetricType.BLOOD_OXYGEN
}

/** Blood pressure reading (mmHg). */
data class BloodPressureRecord(
    override val recordId: String,
    override val collectionTime: String,
    override val userId: String,
    override val deviceMac: String,
    override val deviceModel: String,
    val systolic: Int,
    val diastolic: Int
) : HealthRecord {
    override val metricType = HealthMetricType.BLOOD_PRESSURE
}

/** Blood sugar reading. */
data class BloodSugarRecord(
    override val recordId: String,
    override val collectionTime: String,
    override val userId: String,
    override val deviceMac: String,
    override val deviceModel: String,
    val bloodSugar: Double
) : HealthRecord {
    override val metricType = HealthMetricType.BLOOD_SUGAR
}

/** Heart-rate variability reading. */
data class HrvRecord(
    override val recordId: String,
    override val collectionTime: String,
    override val userId: String,
    override val deviceMac: String,
    override val deviceModel: String,
    val hrv: Int
) : HealthRecord {
    override val metricType = HealthMetricType.HRV
}

/** A single sleep-phase entry within a [SleepRecord]. */
data class SleepPhase(
    /** Unix timestamp (seconds) marking the start of this phase. */
    val startTimestamp: String,
    /** 1 = Light, 2 = Deep, 3 = REM, 4 = Awake. */
    val sleepType: Int,
    /** Duration of this phase in seconds. */
    val durationSeconds: Int
) {
    val sleepTypeLabel: String
        get() = when (sleepType) {
            1 -> "Light"
            2 -> "Deep"
            3 -> "REM"
            4 -> "Awake"
            else -> "Unknown"
        }
}

/** Full sleep session record. */
data class SleepRecord(
    override val recordId: String,
    override val collectionTime: String,
    override val userId: String,
    override val deviceMac: String,
    override val deviceModel: String,
    val startTime: String,
    val endTime: String,
    val sleepDurationMinutes: Int,
    val deepSleepMinutes: Int,
    val deepSleepCount: Int,
    val lightSleepMinutes: Int,
    val lightSleepCount: Int,
    val wakeMinutes: Int,
    val wakeCount: Int,
    val remMinutes: Int,
    val phases: List<SleepPhase>
) : HealthRecord {
    override val metricType = HealthMetricType.SLEEP
}

/** Step / exercise / sport record. */
data class SportRecord(
    override val recordId: String,
    override val collectionTime: String,
    override val userId: String,
    override val deviceMac: String,
    override val deviceModel: String,
    val sportType: Int,
    val steps: Int,
    val distance: Int,
    val calories: Double,
    val startTime: String,
    val endTime: String,
    val exerciseDurationSeconds: Int
) : HealthRecord {
    override val metricType = HealthMetricType.SPORT
}

/** Body temperature reading. */
data class TemperatureRecord(
    override val recordId: String,
    override val collectionTime: String,
    override val userId: String,
    override val deviceMac: String,
    override val deviceModel: String,
    val temperature: Double
) : HealthRecord {
    override val metricType = HealthMetricType.TEMPERATURE
}

/** Breathing / respiration rate reading (breaths per minute). */
data class BreathingRateRecord(
    override val recordId: String,
    override val collectionTime: String,
    override val userId: String,
    override val deviceMac: String,
    override val deviceModel: String,
    val breathingRate: Int
) : HealthRecord {
    override val metricType = HealthMetricType.BREATHING_RATE
}

/** ECG diagnosis flags embedded in an [EcgRecord]. */
data class EcgDiagnosis(
    /** 1 = Normal, 5 = PVC, 9 = Supraventricular, 14 = Noise. */
    val qrsType: Int,
    /** 0 = No atrial fibrillation, 1 = AFib detected. */
    val afFlag: Int
) {
    val isNormal: Boolean get() = qrsType == 1 && afFlag == 0
}

/** Raw ECG record with sample data. */
data class EcgRecord(
    override val recordId: String,
    override val collectionTime: String,
    override val userId: String,
    override val deviceMac: String,
    override val deviceModel: String,
    val heartRate: Int,
    val hrv: Int,
    val systolic: Int,
    val diastolic: Int,
    val age: Int,
    /** 0 = Male, 1 = Female. */
    val sex: Int,
    val diagnosis: EcgDiagnosis?,
    val rawSamples: List<Int>
) : HealthRecord {
    override val metricType = HealthMetricType.ECG
}

/** ECG voltage record (millivolt values). */
data class EcgVoltageRecord(
    override val recordId: String,
    override val collectionTime: String,
    override val userId: String,
    override val deviceMac: String,
    override val deviceModel: String,
    val heartRate: Int,
    val hrv: Int,
    val systolic: Int,
    val diastolic: Int,
    val age: Int,
    val sex: Int,
    val diagnosis: EcgDiagnosis?,
    val voltageSamples: List<Int>
) : HealthRecord {
    override val metricType = HealthMetricType.ECG_VOLTAGE
}

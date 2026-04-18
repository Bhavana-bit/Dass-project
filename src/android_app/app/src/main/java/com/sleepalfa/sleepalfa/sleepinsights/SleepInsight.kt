package com.sleepalfa.sleepalfa.sleepinsights

data class SleepInsight(
    val triggered: Boolean,
    val severity: Severity,
    val disorder: Disorder,
    val title: String,
    val message: String,
    val questions: List<String>
) {
    enum class Severity { URGENT, ATTENTION, WELL }
    enum class Disorder { APNEA, INSOMNIA }
}

data class NightMetrics(
    val spO2: Double = 0.0,
    val br: Double = 0.0,
    val hrAvg: Double = 0.0,
    val totalSleepMin: Int = 0,
    val deepSleepMin: Int = 0,
    val timeInBedMin: Int = 0
)

data class SleepRecordSummary(
    val wakeCount: Int = 0
)

data class HistoryEntry(
    val totalSleepMin: Int = 0,
    val bedtimeMinutes: Int? = null,
    val wakeTimeMinutes: Int? = null
)

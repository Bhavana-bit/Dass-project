zpackage com.sleepalfa.sleepalfa.sleepscore

import com.sleepalfa.sleepalfa.extraction.models.SleepRecord
fun SleepRecord.calculateSleepScore(
    hrAverage: Float = 52f,
    hrv: Float = 55f,
    spO2: Float = 97f,
    breathingRate: Float = 15f,
    optimalDuration: Float = 480f
): SleepScoreCalculator.SleepScoreResult {
    
    // Calculate time in bed from the phases
    // Each phase has a start time and duration, so sum them all
    val timeInBedMinutes = phases.sumOf { it.durationSeconds.toLong() } / 60f
    
    return SleepScoreCalculator.computeSleepScore(
        T = sleepDurationMinutes.toFloat(),
        D = deepSleepMinutes.toFloat(),
        R = remMinutes.toFloat(),
        L = lightSleepMinutes.toFloat(),
        W = wakeMinutes.toFloat(),
        TB = timeInBedMinutes,
        HRavg = hrAverage,
        HRV = hrv,
        SpO2 = spO2,
        BR = breathingRate,
        Topt = optimalDuration
    )
}

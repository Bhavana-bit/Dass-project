package com.sleepalfa.sleepalfa.analysis

import com.sleepalfa.sleepalfa.extraction.models.SleepRecord
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Breakdown of the sleep score for UI display.
 *
 * New fields vs previous version:
 *   - [hrvScore]         replaces nothing — new 10-pt component
 *   - [spo2Score]        replaces nothing — new 5-pt component
 *   - [stageMultiplier]  unchanged — sigmoid damper for absent sleep stages
 *   - [vitalsMultiplier] NEW — sigmoid damper for critically bad HRV / SpO2
 */
data class SleepScoreResult(
    val totalScore: Int,           // 0–100
    val durationScore: Int,        // Out of 40
    val efficiencyScore: Int,      // Out of 20  (was 25 — weight shifted to biometrics)
    val deepSleepScore: Int,       // Out of 15  (was 20)
    val remSleepScore: Int,        // Out of 10  (was 15)
    val hrvScore: Int,             // Out of 10  — NEW
    val spo2Score: Int,            // Out of 5   — NEW
    val debtPenalty: Int,          // Negative (0 to -42)
    val stageMultiplier: Double,   // 0.0–1.0 — sleep stage presence
    val vitalsMultiplier: Double,  // 0.0–1.0 — physiological signal quality
    val algorithmMode: String,     // "Personalized" or "Standard"
    val ratingLabel: String        // "Excellent", "Good", "Fair", "Needs Attention"
)

/**
 * Nocturnal biometric averages for a single sleep session.
 * All fields are nullable — pass null when a sensor reading is unavailable.
 *
 * Sources:
 *   - [nocturnalHrvMs]      HrvRecord.hrv, BodyDataRecord.hrv, CompositeRecord.hrv
 *   - [avgSpo2Pct]          BloodOxygenRecord.spo2, CompositeRecord.spo2
 *   - [avgBreathingRate]    BreathingRateRecord.breathingRate, CompositeRecord.respiratoryRate
 */
data class SleepBiometrics(
    val nocturnalHrvMs: Int?,       // HRV during sleep (ms). null = not available
    val avgSpo2Pct: Int?,           // Average SpO2 during sleep (%). null = not available
    val avgBreathingRate: Int?      // Average breaths/min during sleep. null = not available
)

object SleepScoreCalculator {

    // ─────────────────────────────────────────────────────────────
    // COMPONENT MAXIMA  (must sum to 100)
    // ─────────────────────────────────────────────────────────────
    private const val MAX_DURATION   = 40.0
    private const val MAX_EFFICIENCY = 20.0  // Reduced from 25 — biometrics carry 15 pts
    private const val MAX_DEEP       = 15.0  // Reduced from 20
    private const val MAX_REM        = 10.0  // Reduced from 15
    private const val MAX_HRV        = 10.0  // NEW
    private const val MAX_SPO2       =  5.0  // NEW

    // ─────────────────────────────────────────────────────────────
    // POPULATION FALLBACKS (< 3 nights of history)
    // ─────────────────────────────────────────────────────────────
    private const val FALLBACK_DURATION_MIN  = 450.0  // 7.5 h
    private const val FALLBACK_DEEP_PCT      = 0.18
    private const val FALLBACK_REM_PCT       = 0.22
    private const val FALLBACK_HRV_BASELINE  = 55.0   // ms  (population median)

    private const val MIN_HISTORY = 3

    // ─────────────────────────────────────────────────────────────
    // SIGMOID PARAMETERS — STAGE COMPONENT SCORING
    // ─────────────────────────────────────────────────────────────
    // ratio = actual / baseline fed through sigmoid(k=6, shift=0.65)
    //   ratio=0.0 → ~0 pts  (very bad)
    //   ratio=0.5 → ~32 % of maxPts  (steep middle)
    //   ratio=1.0 → full maxPts
    private const val STAGE_K     = 6.0
    private const val STAGE_SHIFT = 0.65

    // ─────────────────────────────────────────────────────────────
    // SIGMOID PARAMETERS — STAGE PRESENCE MULTIPLIER
    // ─────────────────────────────────────────────────────────────
    // Both stages at 0 → ~0.08  (total ~6 pts regardless of other components)
    // Zero deep only   → ~0.45  (total ~38 pts)
    // Zero REM only    → ~0.63  (total ~57 pts)
    // Both at baseline → 1.0    (no effect)
    private const val PRES_K     = 8.0
    private const val PRES_SHIFT = 0.30
    private const val DEEP_W     = 0.6   // Deep weighted higher (physical recovery)
    private const val REM_W      = 0.40

    // ─────────────────────────────────────────────────────────────
    // VITALS MULTIPLIER THRESHOLDS
    // ─────────────────────────────────────────────────────────────
    // Applied multiplicatively to the full pre-debt score when
    // HRV or SpO2 are clinically alarming.
    //
    // HRV  (at ratio vs baseline):  sigmoid(k=6, shift=0.35)
    //   floor = 0.70 when hrv=0, ramps to 1.0 at baseline
    // SpO2 (%):  linear drop below 94 %
    //   94 % → 1.0,  90 % → 0.60,  <90 % → 0.55
    // Breathing rate: mild damper outside 10–20 bpm
    // Combined floor: 0.50  (prevents sensor noise from collapsing score)
    private const val VITALS_MULT_FLOOR      = 0.50
    private const val HRV_MULT_MIN           = 0.70   // HRV=0 → 0.70
    private const val SPO2_NORMAL_THRESHOLD  = 94
    private const val SPO2_SEVERE_THRESHOLD  = 90
    private const val SPO2_SEVERE_MULT       = 0.55
    private const val BREATHING_NORMAL_LOW   = 10
    private const val BREATHING_NORMAL_HIGH  = 20

    // ─────────────────────────────────────────────────────────────
    // SLEEP DEBT FLOOR
    // ─────────────────────────────────────────────────────────────
    private const val MINIMUM_HEALTHY_DURATION_MIN = 390.0  // 6.5 h

    // ─────────────────────────────────────────────────────────────
    // PUBLIC API
    // ─────────────────────────────────────────────────────────────

    /**
     * Calculates the sleep score.
     *
     * @param current     The sleep record for the night being scored.
     * @param history     Previous nights (last 30 days recommended).
     * @param biometrics  Nocturnal averages for HRV, SpO2, and breathing rate.
     *                    Pass [SleepBiometrics] with all nulls if sensors are unavailable
     *                    — the algorithm applies neutral fallback values.
     */
    fun calculate(
        current: SleepRecord,
        history: List<SleepRecord>,
        biometrics: SleepBiometrics = SleepBiometrics(null, null, null)
    ): SleepScoreResult {

        val totalTimeInBed = current.sleepDurationMinutes + current.wakeMinutes
        if (totalTimeInBed == 0) return emptyResult()

        val validHistory   = history.filter { it.sleepDurationMinutes > 180 }
        val isPersonalized = validHistory.size >= MIN_HISTORY

        // ── Baselines ─────────────────────────────────────────────
        val baselineDurationMin = if (isPersonalized)
            validHistory.map { it.sleepDurationMinutes.toDouble() }.average()
        else FALLBACK_DURATION_MIN

        val baselineDeepPct = if (isPersonalized)
            validHistory.map { it.deepSleepMinutes.toDouble() / it.sleepDurationMinutes }.average()
        else FALLBACK_DEEP_PCT

        val baselineRemPct = if (isPersonalized)
            validHistory.map { it.remMinutes.toDouble() / it.sleepDurationMinutes }.average()
        else FALLBACK_REM_PCT

        // HRV baseline derived from historical biometrics where available
        // Caller is expected to persist per-night HRV alongside SleepRecord.
        // Here we fall back to the population median.
        val baselineHrv = FALLBACK_HRV_BASELINE

        // ── Derived values ────────────────────────────────────────
        val actualHours    = current.sleepDurationMinutes / 60.0
        val baselineHours  = baselineDurationMin / 60.0
        val efficiency     = current.sleepDurationMinutes.toDouble() / totalTimeInBed
        val currentDeepPct = if (current.sleepDurationMinutes > 0)
            current.deepSleepMinutes.toDouble() / current.sleepDurationMinutes else 0.0
        val currentRemPct  = if (current.sleepDurationMinutes > 0)
            current.remMinutes.toDouble() / current.sleepDurationMinutes else 0.0

        // ── Component scores ──────────────────────────────────────
        val durationScore   = calculateDurationScore(actualHours, baselineHours)
        val efficiencyScore = calculateEfficiencyScore(efficiency)
        val deepScore       = calculateStageScore(currentDeepPct, baselineDeepPct, MAX_DEEP)
        val remScore        = calculateStageScore(currentRemPct,  baselineRemPct,  MAX_REM)
        val hrvScore        = calculateHrvScore(biometrics.nocturnalHrvMs, baselineHrv)
        val spo2Score       = (calculateSpo2Score(biometrics.avgSpo2Pct) +
                               calculateBreathingPenalty(biometrics.avgBreathingRate))
                                .coerceAtLeast(0.0)

        // ── Multipliers ───────────────────────────────────────────
        val stageMultiplier  = calculateStagePresenceMultiplier(
            currentDeepPct, currentRemPct, baselineDeepPct, baselineRemPct
        )
        val vitalsMultiplier = calculateVitalsMultiplier(
            biometrics.nocturnalHrvMs, biometrics.avgSpo2Pct,
            biometrics.avgBreathingRate, baselineHrv
        )

        // ── Debt penalty ──────────────────────────────────────────
        val debtPenalty = calculateSleepDebtPenalty(current, validHistory, baselineDurationMin)

        // ── Final score ───────────────────────────────────────────
        // Order of operations:
        //   1. Sum all additive components
        //   2. Apply stage presence multiplier (absent stages → collapse)
        //   3. Apply vitals multiplier (bad HRV/SpO2 → further dampen)
        //   4. Add debt penalty (absolute, not multiplied)
        val raw        = (durationScore + efficiencyScore + deepScore + remScore +
                          hrvScore + spo2Score) * stageMultiplier * vitalsMultiplier + debtPenalty
        val finalScore = raw.roundToInt().coerceIn(0, 100)

        return SleepScoreResult(
            totalScore        = finalScore,
            durationScore     = durationScore.roundToInt(),
            efficiencyScore   = efficiencyScore.roundToInt(),
            deepSleepScore    = deepScore.roundToInt(),
            remSleepScore     = remScore.roundToInt(),
            hrvScore          = hrvScore.roundToInt(),
            spo2Score         = spo2Score.roundToInt(),
            debtPenalty       = debtPenalty,
            stageMultiplier   = stageMultiplier,
            vitalsMultiplier  = vitalsMultiplier,
            algorithmMode     = if (isPersonalized) "Personalized" else "Standard",
            ratingLabel       = getRatingLabel(finalScore)
        )
    }

    // ─────────────────────────────────────────────────────────────
    // COMPONENT SCORING
    // ─────────────────────────────────────────────────────────────

    /** Duration score (40 pts). Deviation from personal optimal in hours. */
    private fun calculateDurationScore(actualHours: Double, baselineHours: Double): Double {
        val deviation = abs(actualHours - baselineHours)
        return when {
            deviation <= 0.5 -> 40.0
            deviation <= 1.0 -> 30.0
            deviation <= 1.5 -> 20.0
            else             -> 10.0
        }
    }

    /** Efficiency score (20 pts). Time asleep / time in bed. */
    private fun calculateEfficiencyScore(efficiency: Double): Double {
        return when {
            efficiency >= 0.90 -> 20.0
            efficiency >= 0.85 -> 16.0
            efficiency >= 0.80 -> 12.0
            else               -> MAX_EFFICIENCY * (efficiency / 0.80) * 0.5
        }
    }

    /**
     * Stage score — sigmoid curve, 0 to maxPts.
     * ratio = actual_pct / baseline_pct
     *   0.0 → ~0 pts  |  0.5 → ~32 % of max  |  1.0 → full maxPts
     */
    private fun calculateStageScore(current: Double, baseline: Double, maxPts: Double): Double {
        if (baseline <= 0.0 || current <= 0.0) return 0.0
        val ratio      = current / baseline
        val normAtOne  = sigmoid(1.0, STAGE_K, STAGE_SHIFT)
        val rawSigmoid = sigmoid(ratio, STAGE_K, STAGE_SHIFT)
        return (rawSigmoid / normAtOne * maxPts).coerceIn(0.0, maxPts)
    }

    /**
     * HRV score (10 pts).
     * Uses the same sigmoid as stage scoring against the HRV baseline.
     * Neutral value (5 pts) returned when no sensor data is available.
     *
     * Data sources: HrvRecord.hrv, BodyDataRecord.hrv, CompositeRecord.hrv
     */
    private fun calculateHrvScore(hrvMs: Int?, baselineHrv: Double): Double {
        hrvMs ?: return 5.0   // Neutral — sensor unavailable
        if (hrvMs <= 0) return 0.0
        val ratio      = hrvMs / baselineHrv.coerceAtLeast(1.0)
        val normAtOne  = sigmoid(1.0, STAGE_K, STAGE_SHIFT)
        val rawSigmoid = sigmoid(ratio, STAGE_K, STAGE_SHIFT)
        return (rawSigmoid / normAtOne * MAX_HRV).coerceIn(0.0, MAX_HRV)
    }

    /**
     * SpO2 score (5 pts).
     * Clinical thresholds applied as a piecewise linear curve:
     *   ≥ 97 %  → 5.0 pts (normal)
     *   95–97 % → gentle drop
     *   93–95 % → 3.0 pts
     *   90–93 % → 1.0 pt
     *   < 90 %  → 0 pts (severe hypoxia)
     *
     * Neutral value (2.5 pts) returned when no sensor data is available.
     *
     * Data sources: BloodOxygenRecord.spo2, CompositeRecord.spo2
     */
    private fun calculateSpo2Score(spo2Avg: Int?): Double {
        spo2Avg ?: return 2.5  // Neutral — sensor unavailable
        return when {
            spo2Avg >= 97 -> 5.0
            spo2Avg >= 95 -> 5.0 - (97 - spo2Avg) * 0.5
            spo2Avg >= 93 -> 3.0 - (95 - spo2Avg) * 1.0
            spo2Avg >= 90 -> 1.0 - (93 - spo2Avg) * 0.33
            else          -> 0.0
        }
    }

    /**
     * Breathing rate penalty (subtracted from SpO2 score, capped at 0).
     * Normal nocturnal range: 12–16 bpm.
     * Outside 10–20 bpm = abnormal; penalty applied to SpO2 score.
     *
     * Data sources: BreathingRateRecord.breathingRate, CompositeRecord.respiratoryRate
     */
    private fun calculateBreathingPenalty(breathingRate: Int?): Double {
        breathingRate ?: return 0.0
        return when {
            breathingRate in 12..16 -> 0.0
            breathingRate < 12      -> -1.0 * (12 - breathingRate)
            else                    -> -1.0 * (breathingRate - 16)
        }
    }

    // ─────────────────────────────────────────────────────────────
    // MULTIPLIERS
    // ─────────────────────────────────────────────────────────────

    /**
     * Stage presence multiplier (0.0–1.0).
     * Sigmoid damper so absent sleep stages collapse the total score
     * even when duration and efficiency are perfect.
     *
     *   Both at baseline → 1.0  (no effect)
     *   Zero deep only   → ~0.45
     *   Zero REM only    → ~0.63
     *   Both zero        → ~0.08
     */
    private fun calculateStagePresenceMultiplier(
        deepPct: Double, remPct: Double,
        baselineDeep: Double, baselineRem: Double
    ): Double {
        val deepRatio = deepPct / baselineDeep.coerceAtLeast(0.01)
        val remRatio  = remPct  / baselineRem.coerceAtLeast(0.01)
        val combined  = DEEP_W * sigmoid(deepRatio, PRES_K, PRES_SHIFT) +
                        REM_W  * sigmoid(remRatio,  PRES_K, PRES_SHIFT)
        val normFull  = (DEEP_W + REM_W) * sigmoid(1.0, PRES_K, PRES_SHIFT)
        return (combined / normFull).coerceIn(0.0, 1.0)
    }

    /**
     * Vitals multiplier (0.50–1.0).
     * Applied multiplicatively AFTER the stage multiplier when HRV, SpO2,
     * or breathing rate are clinically alarming. Normal readings → 1.0.
     *
     * HRV damper (sigmoid, shift=0.35):
     *   hrv=0          → ×0.70
     *   hrv=baseline   → ×1.0
     *
     * SpO2 damper (piecewise linear):
     *   ≥ 94 %  → ×1.0
     *   90–94 % → ×0.60–1.0
     *   < 90 %  → ×0.55
     *
     * Breathing damper:
     *   10–20 bpm      → ×1.0
     *   outside 10–20  → ×0.90–0.95
     *
     * Combined floor: 0.50 — prevents sensor noise from collapsing the score.
     */
    private fun calculateVitalsMultiplier(
        hrvMs: Int?, spo2Avg: Int?, breathingRate: Int?, baselineHrv: Double
    ): Double {
        var mult = 1.0

        // HRV damper
        if (hrvMs != null) {
            val ratio    = hrvMs / baselineHrv.coerceAtLeast(1.0)
            val raw      = sigmoid(ratio, k = 6.0, shift = 0.35)
            val norm     = sigmoid(1.0,   k = 6.0, shift = 0.35)
            val hrvMult  = HRV_MULT_MIN + (1.0 - HRV_MULT_MIN) * (raw / norm)
            mult *= hrvMult
        }

        // SpO2 damper
        if (spo2Avg != null) {
            val spo2Mult = when {
                spo2Avg >= SPO2_NORMAL_THRESHOLD -> 1.0
                spo2Avg >= SPO2_SEVERE_THRESHOLD ->
                    0.60 + (spo2Avg - SPO2_SEVERE_THRESHOLD).toDouble() /
                           (SPO2_NORMAL_THRESHOLD - SPO2_SEVERE_THRESHOLD) * 0.40
                else -> SPO2_SEVERE_MULT
            }
            mult *= spo2Mult
        }

        // Breathing damper
        if (breathingRate != null) {
            val brMult = when {
                breathingRate in BREATHING_NORMAL_LOW..BREATHING_NORMAL_HIGH -> 1.0
                breathingRate < BREATHING_NORMAL_LOW ||
                breathingRate > 25                                            -> 0.90
                else                                                          -> 0.95
            }
            mult *= brMult
        }

        return mult.coerceIn(VITALS_MULT_FLOOR, 1.0)
    }

    /**
     * Sleep debt penalty (0 to -42 pts).
     * Uses effectiveBaseline = max(personal, 6.5 h) so a degraded
     * personal baseline cannot erase the debt penalty.
     */
    private fun calculateSleepDebtPenalty(
        current: SleepRecord,
        history: List<SleepRecord>,
        baselineDurationMin: Double
    ): Int {
        val effectiveBaseline   = maxOf(baselineDurationMin, MINIMUM_HEALTHY_DURATION_MIN)
        val recentNights        = (history.take(6) + current)
        val cumulativeDebtHours = recentNights.sumOf { record ->
            (effectiveBaseline - record.sleepDurationMinutes) / 60.0
        }
        return when {
            cumulativeDebtHours <= 0   ->  0
            cumulativeDebtHours <= 2.0 -> -7
            cumulativeDebtHours <= 4.0 -> -15
            cumulativeDebtHours <= 6.0 -> -27
            else                       -> -42
        }
    }

    // ─────────────────────────────────────────────────────────────
    // UTILITIES
    // ─────────────────────────────────────────────────────────────

    private fun sigmoid(x: Double, k: Double, shift: Double): Double =
        1.0 / (1.0 + exp(-k * (x - shift)))

    private fun calculateStdDev(values: List<Double>): Double {
        if (values.size < 2) return 0.0
        val mean = values.average()
        return sqrt(values.sumOf { (it - mean).pow(2) } / (values.size - 1))
    }

    private fun getRatingLabel(score: Int): String = when (score) {
        in 90..100 -> "Excellent"
        in 80..89  -> "Good"
        in 60..79  -> "Fair"
        else       -> "Needs Attention"
    }

    private fun emptyResult() = SleepScoreResult(
        0, 0, 0, 0, 0, 0, 0, 0, 0.0, 0.0, "No Data", "N/A"
    )
}

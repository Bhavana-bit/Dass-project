package com.sleepalfa.sleepalfa.analysis

import com.sleepalfa.sleepalfa.extraction.models.SleepRecord
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Breakdown of the sleep score for UI display.
 */
data class SleepScoreResult(
    val totalScore: Int,          // 0-100
    val durationScore: Int,       // Out of 40
    val efficiencyScore: Int,     // Out of 25
    val deepSleepScore: Int,      // Out of 20
    val remSleepScore: Int,       // Out of 15
    val debtPenalty: Int,         // Negative value (e.g., -10)
    val algorithmMode: String,    // "Personalized" or "Standard (No History)"
    val ratingLabel: String       // "Excellent", "Good", etc.
)

object SleepScoreCalculator {

    // ─────────────────────────────────────────────────────────────
    // CONFIGURATION & WEIGHTS
    // ─────────────────────────────────────────────────────────────
    private const val MAX_SCORE_DURATION = 40.0
    private const val MAX_SCORE_EFFICIENCY = 25.0
    private const val MAX_SCORE_DEEP = 20.0
    private const val MAX_SCORE_REM = 15.0

    // Fallback Norms (Used when user has no history)
    private const val FALLBACK_OPTIMAL_DURATION_MIN = 450.0 // 7.5 Hours
    private const val FALLBACK_DEEP_PERCENT = 0.18          // 18%
    private const val FALLBACK_REM_PERCENT = 0.22           // 22%

    // Minimum nights of history required to switch to "Personalized" scoring
    private const val MIN_HISTORY_FOR_PERSONALIZATION = 3

    /**
     * Calculates the sleep score.
     *
     * @param current The sleep record for the night you are scoring.
     * @param history The list of previous nights (last 30 days recommended) to calculate baselines/debt.
     */
    fun calculate(current: SleepRecord, history: List<SleepRecord>): SleepScoreResult {

        // 1. Determine Total Time in Bed
        // We assume sleepDurationMinutes is actual sleep, and wakeMinutes is time awake in bed.
        val totalTimeInBed = current.sleepDurationMinutes + current.wakeMinutes
        if (totalTimeInBed == 0) return emptyResult()

        // 2. Determine Mode (Standard vs Personalized)
        val validHistory = history.filter { it.sleepDurationMinutes > 180 } // Filter out naps/errors
        val isPersonalized = validHistory.size >= MIN_HISTORY_FOR_PERSONALIZATION

        // 3. Calculate Baselines
        val baselineDuration = if (isPersonalized) validHistory.map { it.sleepDurationMinutes.toDouble() }.average() else FALLBACK_OPTIMAL_DURATION_MIN
        val baselineDeepPct = if (isPersonalized) validHistory.map { it.deepSleepMinutes.toDouble() / it.sleepDurationMinutes }.average() else FALLBACK_DEEP_PERCENT
        val baselineRemPct = if (isPersonalized) validHistory.map { it.remMinutes.toDouble() / it.sleepDurationMinutes }.average() else FALLBACK_REM_PERCENT

        // --- COMPONENT 1: DURATION (40 pts) ---
        // Logic: Deviation from baseline.
        val durationDiffHours = abs(current.sleepDurationMinutes - baselineDuration) / 60.0
        val durationScore = calculateDurationScore(durationDiffHours)

        // --- COMPONENT 2: EFFICIENCY (25 pts) ---
        // Logic: (Time Asleep / Time in Bed). This is universal, doesn't need personalization.
        val efficiency = current.sleepDurationMinutes.toDouble() / totalTimeInBed
        val efficiencyScore = calculateEfficiencyScore(efficiency)

        // --- COMPONENT 3: DEEP SLEEP % (20 pts) ---
        val currentDeepPct = current.deepSleepMinutes.toDouble() / current.sleepDurationMinutes
        val deepStdDev = if (isPersonalized) calculateStdDev(validHistory.map { it.deepSleepMinutes.toDouble() / it.sleepDurationMinutes }) else 0.05
        val deepScore = calculateStageScore(currentDeepPct, baselineDeepPct, deepStdDev, MAX_SCORE_DEEP)

        // --- COMPONENT 4: REM SLEEP % (15 pts) ---
        val currentRemPct = current.remMinutes.toDouble() / current.sleepDurationMinutes
        val remStdDev = if (isPersonalized) calculateStdDev(validHistory.map { it.remMinutes.toDouble() / it.sleepDurationMinutes }) else 0.05
        val remScore = calculateStageScore(currentRemPct, baselineRemPct, remStdDev, MAX_SCORE_REM)

        // --- COMPONENT 5: SLEEP DEBT PENALTY ---
        // Sum of (Optimal - Actual) over last 7 entries
        val debtPenalty = calculateSleepDebtPenalty(current, validHistory, baselineDuration)

        // --- FINAL CALCULATION ---
        val rawTotal = (durationScore + efficiencyScore + deepScore + remScore + debtPenalty)
        val finalScore = rawTotal.roundToInt().coerceIn(0, 100)

        return SleepScoreResult(
            totalScore = finalScore,
            durationScore = durationScore.roundToInt(),
            efficiencyScore = efficiencyScore.roundToInt(),
            deepSleepScore = deepScore.roundToInt(),
            remSleepScore = remScore.roundToInt(),
            debtPenalty = debtPenalty,
            algorithmMode = if (isPersonalized) "Personalized" else "Standard",
            ratingLabel = getRatingLabel(finalScore)
        )
    }

    // ─────────────────────────────────────────────────────────────
    // SCORING LOGIC HELPERS
    // ─────────────────────────────────────────────────────────────

    private fun calculateDurationScore(deviationHours: Double): Double {
        // Pulsyn Logic:
        // <= 0.5hr dev: Full 40pts
        // <= 1.0hr dev: 30pts
        // <= 1.5hr dev: 20pts
        // > 1.5hr dev: 10pts (or linearly scale down)
        return when {
            deviationHours <= 0.5 -> MAX_SCORE_DURATION
            deviationHours <= 1.0 -> MAX_SCORE_DURATION * 0.75 // 30 pts
            deviationHours <= 1.5 -> MAX_SCORE_DURATION * 0.50 // 20 pts
            deviationHours <= 2.5 -> MAX_SCORE_DURATION * 0.25 // 10 pts
            else -> 0.0
        }
    }

    private fun calculateEfficiencyScore(efficiency: Double): Double {
        // Efficiency is universal.
        // >= 90%: Excellent (Full pts)
        // 85-90%: Good
        // < 80%: Poor
        return when {
            efficiency >= 0.90 -> MAX_SCORE_EFFICIENCY
            efficiency >= 0.85 -> MAX_SCORE_EFFICIENCY * 0.8 // 20 pts
            efficiency >= 0.80 -> MAX_SCORE_EFFICIENCY * 0.6 // 15 pts
            else -> MAX_SCORE_EFFICIENCY * (efficiency / 0.80) * 0.5 // Heavy penalty below 80%
        }
    }

    /**
     * Calculates score for Deep or REM based on Z-Score (Standard Deviation distance).
     */
    private fun calculateStageScore(current: Double, baseline: Double, stdDev: Double, maxPoints: Double): Double {
        // Prevent divide by zero if stdDev is extremely small (consistent data)
        val safeStdDev = if (stdDev < 0.01) 0.01 else stdDev

        // Z-Score = (Actual - Mean) / StdDev
        val zScore = (current - baseline) / safeStdDev
        val absZ = abs(zScore)

        // Pulsyn Logic Adaptation:
        // Within 0.5 SD (Very normal for you) -> Full Points
        // Within 1.0 SD -> 80% Points
        // Within 1.5 SD -> 60% Points
        // Else -> Low Points
        return when {
            absZ <= 0.5 -> maxPoints
            absZ <= 1.0 -> maxPoints * 0.8
            absZ <= 2.0 -> maxPoints * 0.5
            else -> maxPoints * 0.25
        }
    }

    private fun calculateSleepDebtPenalty(
        current: SleepRecord,
        history: List<SleepRecord>,
        baselineDuration: Double
    ): Int {
        // Look at last 7 records (including current, or excluding depending on implementation preference)
        val recentHistory = (history.take(6) + current)

        var cumulativeDebtMinutes = 0.0

        for (record in recentHistory) {
            val actual = record.sleepDurationMinutes
            // Debt = Optimal - Actual
            // If we slept 6h and need 8h, debt is +120m.
            // If we slept 9h and need 8h, we pay back -60m.
            val debt = baselineDuration - actual
            cumulativeDebtMinutes += debt
        }

        // Convert to hours
        val debtHours = cumulativeDebtMinutes / 60.0

        // Penalty Scale (Based on prompt)
        // 0-2 hours debt: -5
        // 2-4 hours debt: -15
        // 4-6 hours debt: -25
        // 6+ hours debt: -40
        // We only penalize positive debt (lack of sleep). Oversleeping (negative debt) is capped at 0 penalty here.
        return when {
            debtHours <= 0 -> 0 // No debt
            debtHours <= 2.0 -> -5
            debtHours <= 4.0 -> -15
            debtHours <= 6.0 -> -25
            else -> -40
        }
    }
    private fun calculateStdDev(values: List<Double>): Double {
        if (values.size < 2) return 0.0
        val mean = values.average()
        val sumSquaredDiff = values.sumOf { (it - mean).pow(2) }
        return sqrt(sumSquaredDiff / (values.size - 1))
    }

    private fun getRatingLabel(score: Int): String {
        return when (score) {
            in 90..100 -> "Excellent"
            in 80..89 -> "Good"
            in 60..79 -> "Fair"
            else -> "Needs Attention"
        }
    }

    private fun emptyResult() = SleepScoreResult(0, 0, 0, 0, 0, 0, "No Data", "N/A")
}
package com.sleepalfa.sleepalfa.sleepscore

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.round

/**
 * SLEEP SCORE ALGORITHM
 * ---------------------
 * Components:
 *   1) Duration Score   (0–40)   40%
 *   2) Quality Score    (0–30)   30%
 *   3) Recovery Score   (0–30)   30%
 */

object SleepScoreCalculator {

    // ─────────────────────────────────────────────
    // SENSOR VALIDITY BOUNDS
    // ─────────────────────────────────────────────

    private const val TOPT_DEFAULT = 480f   // minutes (8 hours) — Sleep Foundation adult recommendation

    private const val HR_LOWER_BOUND = 30    // bpm — below = cardiac emergency / sensor noise
    private const val HR_UPPER_BOUND = 150   // bpm — above = tachyarrhythmia / sensor noise during sleep

    private const val HRV_LOWER_BOUND = 10    // ms  — below = severe autonomic dysfunction / sensor noise
    private const val HRV_UPPER_BOUND = 160   // ms  — above = likely atrial fibrillation artefact on PPG

    private const val SPO2_LOWER_BOUND = 70    // %   — below = near cyanosis, almost certainly sensor error
    private const val SPO2_UPPER_BOUND = 100   // %   — above = physically impossible

    private const val BR_LOWER_BOUND = 4     // breaths/min — below = sensor failure
    private const val BR_UPPER_BOUND = 30    // breaths/min — above = sensor artefact / severe pathology


    // ─────────────────────────────────────────────
    // HELPER (when sudden spikes come in any parameter then instead of giving fixed penalty we will give penalty according to the value (this makes more accurate))
    // ─────────────────────────────────────────────

    private fun expDecay(value: Float, center: Float, spread: Float): Float {
        /**
         * Returns 1.0 when value == center.
         * this is used to manage the penalty according to the recorded value of the parameter(if deviation is less penalty will be less and vice versa)
         * rather than linear (because it causes huge spikes in sleepscore) exponential works better
         */
        return exp(-abs(value - center) / spread)
    }


    // ─────────────────────────────────────────────
    // 1. DURATION SCORE  (0–40)
    // ─────────────────────────────────────────────

    fun computeDurationScore(T: Float, Topt: Float = TOPT_DEFAULT): Float {
        /**
         * Scores how close total sleep time (T) is to the optimal target (Topt).
         * Linear up to Topt, capped at 40.
         */
        if (Topt <= 0) return 0f
        return round(min(40f, (T / Topt) * 40f) * 100) / 100
    }


    // ─────────────────────────────────────────────
    // 2. QUALITY SCORE  (0–30)
    // ─────────────────────────────────────────────

    fun computeQualityScore(
        T: Float, D: Float, R: Float, L: Float, W: Float, TB: Float
    ): Float {
        /**
         * Evaluates sleep stage balance, interruptions, and efficiency.
         *
         * Parameters:
         *     T  – total sleep minutes (sum of all sessions, gaps NOT included)
         *     D  – deep sleep minutes
         *     R  – REM sleep minutes
         *     L  – light sleep minutes
         *     W  – wake minutes (gap between sessions)
         *     TB – time in bed (first session start → last session end, gaps included)
         */

        if (T <= 0) {                          // if no sleep
            return 0f
        }

        var totalSleep = T
        if (TB > 0 && T > TB) {              // if total sleep time exceeds time in bed
            totalSleep = TB
        }

        if (D + R + L == 0f) {                 // if no stage data at all but there is sleep time(maybe due to PPG sensor failure)
            return 15f
        }

        // stage totals don't match T
        var deepSleep = D
        var remSleep = R
        var lightSleep = L
        var wakeTime = W

        val stageTotal = D + R + L + W
        // if the diff between stage total and T is <10mins it is negligible, otherwise it should be scaled
        if (stageTotal > 0 && abs(stageTotal - totalSleep) > 10) {
            val scale = totalSleep / stageTotal
            deepSleep *= scale
            remSleep *= scale
            lightSleep *= scale
            wakeTime *= scale
        }

        // Deep Sleep Score (0–10) — ideal 15–20% (if it's value is beyond the region it should be scaled with the avg of ideal range which is 18%)
        val deepPct = deepSleep / totalSleep
        val deepScore = if (deepPct in 0.15f..0.20f) 10f else maxOf(0f, 10f * (1f - abs(deepPct - 0.18f)))

        // REM Score (0–10) — ideal 20–25% if it's value is beyond the region it should be scaled with the avg of ideal range which is 22%)
        val remPct = remSleep / totalSleep
        val remScore = if (remPct in 0.20f..0.25f) 10f else maxOf(0f, 10f * (1f - abs(remPct - 0.22f)))

        // Wake Score (0–5) — exponential decay, gentler for small wake ratios but if wake time increases gives harsh penalty
        val wakeScore = maxOf(0f, 5f * exp(-(wakeTime / totalSleep) * 4f))

        // Efficiency Score (0–5)  — linear up to 85% efficiency, capped at 5.0
        val efficiencyScore = if (TB <= 0) {                        // if TB <=0
            0f
        } else {
            min(5f, 5f * (totalSleep / TB))
        }

        return round(min(30f, deepScore + remScore + wakeScore + efficiencyScore) * 100) / 100
    }


    // ─────────────────────────────────────────────
    // 3. RECOVERY SCORE  (0–30)
    // ─────────────────────────────────────────────

    fun computeRecoveryScore(
        HRavg: Float,
        HRV: Float,
        SpO2: Float,
        BR: Float,
    ): Float {
        /**
         * Measures physiological recovery via HR, HRV, SpO2, and breathing rate.
         *
         * HRavg and HRV must be computed from readings that fall within
         * actual sleep session timestamps only (exclude awake gaps)
         * Use preprocessSessions() to filter correctly before calling this.
         */

        // Heart Rate Score (0–10)
        val hrScore = when {
            HRavg < HR_LOWER_BOUND || HRavg > HR_UPPER_BOUND -> {
                0f                              // sensor error
            }
            HRavg in 40f..65f -> {
                10f                             // ideal range = full score
            }
            HRavg < 40 -> {
                10f * expDecay(HRavg, center = 40f, spread = 10f)  //using helper for normalising (as HRavg <40 it is very dangerous so harsh penalty)
            }
            else -> {
                10f * expDecay(HRavg, center = 65f, spread = 20f)  //using helper for normalising (as HRavg >65 it is not good so we give just moderate penalty)
            }
        }
        val finalHRScore = maxOf(0f, hrScore)

        // HRV Score (0–10) — ideal 40–80 ms
        val hrvScore = when {
            HRV < HRV_LOWER_BOUND || HRV > HRV_UPPER_BOUND -> {
                0f                             // sensor error
            }
            HRV in 40f..80f -> {
                10f                        // ideal range = full score
            }
            else -> {
                maxOf(0f, 10f * expDecay(HRV, center = 55f, spread = 25f))   //using helper for normalising (we don't give harsh penalty as it is based on individual variability)
            }
        }

        // SpO2 Score (0–5)
        val spO2Score = when {
            SpO2 > SPO2_UPPER_BOUND || SpO2 < SPO2_LOWER_BOUND -> {
                0f                            // sensor error
            }
            SpO2 >= 96 -> {
                5f                   // 96–100%: normal  / ideal range
            }
            SpO2 >= 94 -> {
                4f
            }
            SpO2 >= 92 -> {
                3f
            }
            else -> {
                1f                            // 70–91%: clinically concerning
            }
        }

        // Breathing Rate Score (0–5) — ideal 12–18 br/min
        val brScore = when {
            BR < BR_LOWER_BOUND || BR > BR_UPPER_BOUND -> {
                0f                              // sensor error
            }
            BR in 12f..18f -> {
                5f                   // ideal range = full score
            }
            else -> {
                maxOf(0f, 5f - abs(BR - 16f) * 0.5f) // linear penalty of 0.5 points per br/min outside the ideal center (16 br/min), capped at 5 points
            }
        }

        return round(min(30f, finalHRScore + hrvScore + spO2Score + brScore) * 100) / 100
    }


    // ─────────────────────────────────────────────
    // 4. SESSION PREPROCESSOR
    // ─────────────────────────────────────────────

    data class SessionData(
        val startTimeMs: Long,
        val endTimeMs: Long,
        val totalMin: Float,
        val deepMin: Float,
        val remMin: Float,
        val lightMin: Float,
        val wakeMin: Float
    )

    data class PhysioReading(
        val timestampMs: Long,
        val metric: String,  // "heart_rate" | "hrv" | "blood_oxygen" | "breathing_rate"
        val value: Float
    )

    data class PreprocessedData(
        val T: Float,
        val D: Float,
        val R: Float,
        val L: Float,
        val W: Float,
        val TB: Float,
        val HRavg: Float,
        val HRV: Float,
        val SpO2: Float,
        val BR: Float
    )

    fun preprocessSessions(sessions: List<SessionData>, physioRecords: List<PhysioReading>): PreprocessedData {
        /**
         * Merges multiple sleep sessions into a single input dict for computeSleepScore.
         *
         * Why this exists:
         * YCBT Ring split one night into 2+ sessions with gaps between them.so we manage data accordingly
         *
         * Parameters:
         *     sessions: list of SessionData:
         *         { startTimeMs, endTimeMs, totalMin, deepMin, remMin, lightMin, wakeMin }
         *
         *     physioRecords: list of PhysioReading:
         *         { timestampMs, metric, value }
         *         metric values: "heart_rate" | "hrv" | "blood_oxygen" | "breathing_rate"
         *
         * Returns:
         *     PreprocessedData with keys: T, D, R, L, W, TB, HRavg, HRV, SpO2, BR
         *     — ready to use directly with computeSleepScore()
         */
        if (sessions.isEmpty()) {
            return PreprocessedData(
                T = 0f, D = 0f, R = 0f, L = 0f, W = 0f, TB = 0f,
                HRavg = 52f, HRV = 55f, SpO2 = 97f, BR = 15f
            )
        }

        val sortedSessions = sessions.sortedBy { it.startTimeMs }

        val T = sortedSessions.sumOf { it.totalMin.toDouble() }.toFloat()
        val D = sortedSessions.sumOf { it.deepMin.toDouble() }.toFloat()
        val R = sortedSessions.sumOf { it.remMin.toDouble() }.toFloat()
        val L = sortedSessions.sumOf { it.lightMin.toDouble() }.toFloat()
        var W = sortedSessions.sumOf { it.wakeMin.toDouble() }.toFloat()

        val TB = (sortedSessions.last().endTimeMs - sortedSessions.first().startTimeMs) / 60000f

        // add inter-session gaps to W
        for (i in 0 until sortedSessions.size - 1) {
            val gapMin = (sortedSessions[i + 1].startTimeMs - sortedSessions[i].endTimeMs) / 60000f
            if (gapMin > 0) {
                W += gapMin
            }
        }

        // exclude physio readings that fall in gaps (awake readings)
        fun inSession(tsMs: Long): Boolean {
            return sortedSessions.any { it.startTimeMs <= tsMs && tsMs <= it.endTimeMs }
        }

        fun avg(metric: String, default: Float): Float {
            val vals = physioRecords
                .filter { it.metric == metric && inSession(it.timestampMs) }
                .map { it.value }
            return if (vals.isNotEmpty()) {
                round(vals.sum() / vals.size * 10) / 10
            } else {
                default
            }
        }

        return PreprocessedData(
            T = T, D = D, R = R, L = L, W = round(W * 10) / 10, TB = round(TB * 10) / 10,
            HRavg = avg("heart_rate", 52f),
            HRV = avg("hrv", 55f),
            SpO2 = avg("blood_oxygen", 97f),
            BR = avg("breathing_rate", 15f),
        )
    }


    // ─────────────────────────────────────────────
    // 5. FINAL SLEEP SCORE  (0–100)
    // ─────────────────────────────────────────────

    data class SleepScoreResult(
        val sleepScore: Float,
        val grade: String,
        val durationScore: Float,
        val qualityScore: Float,
        val recoveryScore: Float,
        val note: String? = null
    )

    fun computeSleepScore(
        T: Float,
        D: Float,
        R: Float,
        L: Float,
        W: Float,
        TB: Float,
        HRavg: Float = 52f,
        HRV: Float = 55f,
        SpO2: Float = 97f,
        BR: Float = 15f,
        Topt: Float = TOPT_DEFAULT,
    ): SleepScoreResult {
        /**
         * Compute the overall sleep score (0–100).
         *
         * For single-session data  → pass values directly.
         * For multi-session data   → use preprocessSessions() first, then pass the values.
         */
        if (T <= 0) {
            return SleepScoreResult(
                sleepScore = 0f,
                grade = "No Sleep",
                durationScore = 0f,
                qualityScore = 0f,
                recoveryScore = 0f,
                note = "No sleep detected."
            )
        }

        val d = computeDurationScore(T, Topt)
        val q = computeQualityScore(T, D, R, L, W, TB)
        val r = computeRecoveryScore(HRavg, HRV, SpO2, BR)
        val total = round(min(100f, d + q + r) * 100) / 100

        val grade = when {
            total >= 90 -> "Excellent"
            total >= 75 -> "Good"
            total >= 60 -> "Average"
            else -> "Poor"
        }

        return SleepScoreResult(
            sleepScore = total,
            grade = grade,
            durationScore = d,
            qualityScore = q,
            recoveryScore = r,
        )
    }
}

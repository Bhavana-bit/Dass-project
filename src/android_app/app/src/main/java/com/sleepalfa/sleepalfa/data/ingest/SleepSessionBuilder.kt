package com.sleepalfa.sleepalfa.data.ingest

import com.sleepalfa.sleepalfa.extraction.models.SleepPhase
import com.sleepalfa.sleepalfa.extraction.models.SleepRecord

/**
 * Canonical, Firestore-ready representation of a sleep session after all
 * merging. Aggregates are derived from [phases] when the session is built,
 * so the doc is always internally consistent.
 *
 * Ids are computed by [DocIds.sleepSession] (device MAC + earliest
 * [startTimeIso]), so merging two overlapping nights produces the same id
 * regardless of which half came from which BLE sync.
 */
internal data class SleepSessionDoc(
    val sessionId: String,
    val deviceMac: String,
    val deviceModel: String,
    val startTimeIso: String,
    val endTimeIso: String,
    val startMillis: Long,
    val endMillis: Long,
    val phases: List<SleepPhase>,
    val deepSleepMinutes: Int,
    val lightSleepMinutes: Int,
    val remMinutes: Int,
    val wakeMinutes: Int,
    val durationMinutes: Int,
    val deepSleepCount: Int,
    val lightSleepCount: Int,
    val wakeCount: Int
) {
    /** True when this session's window contains [millis] (inclusive at both ends). */
    fun contains(millis: Long): Boolean = millis in startMillis..endMillis
}

/**
 * Converts raw [SleepRecord]s into [SleepSessionDoc]s and merges overlapping
 * or adjacent sessions into a single canonical doc.
 *
 * Merge policy (`A` and `B` interval-overlap or touch):
 *   - `startTime = min(A.start, B.start)` (earliest)
 *   - `endTime   = max(A.end, B.end)`     (latest)
 *   - `phases    = union deduped by startTimestamp; on conflict keep the
 *                  longer duration, which is what the ring emits after the
 *                  phase actually completes.`
 *   - aggregates are recomputed from the deduped phase list.
 *
 * Transitive overlaps are handled via a sweep: sessions sorted by start,
 * then extended while the next one overlaps the current merged interval.
 */
internal object SleepSessionBuilder {

    fun fromRecord(record: SleepRecord): SleepSessionDoc? {
        val startMs = TimestampParser.epochMillis(record.startTime) ?: return null
        val endMs = TimestampParser.epochMillis(record.endTime)
            ?: (startMs + record.sleepDurationMinutes.coerceAtLeast(0) * 60_000L)
        val phases = normalisePhases(record.phases)
        return materialise(
            deviceMac = record.deviceMac,
            deviceModel = record.deviceModel,
            startMs = startMs,
            endMs = endMs,
            startIso = record.startTime,
            endIso = record.endTime,
            phases = phases,
            sdkWakeMinutes = record.wakeMinutes
        )
    }

    /**
     * Merge a list of [SleepSessionDoc]s that all belong to the same night
     * (caller has pre-grouped them by overlap). Returns one canonical doc.
     */
    fun merge(sessions: List<SleepSessionDoc>): SleepSessionDoc {
        require(sessions.isNotEmpty())
        if (sessions.size == 1) return sessions.single()

        val earliest = sessions.minBy { it.startMillis }
        val latest = sessions.maxBy { it.endMillis }
        val unionedPhases = dedupePhases(sessions.flatMap { it.phases })

        return materialise(
            deviceMac = earliest.deviceMac,
            deviceModel = earliest.deviceModel.ifBlank { latest.deviceModel },
            startMs = earliest.startMillis,
            endMs = latest.endMillis,
            startIso = earliest.startTimeIso,
            endIso = latest.endTimeIso,
            phases = unionedPhases
        )
    }

    /** Group sessions (plus any others that overlap them) by overlap. */
    fun groupByOverlap(sessions: List<SleepSessionDoc>): List<List<SleepSessionDoc>> {
        if (sessions.isEmpty()) return emptyList()
        val sorted = sessions.sortedBy { it.startMillis }
        val groups = mutableListOf<MutableList<SleepSessionDoc>>()
        var current = mutableListOf(sorted.first())
        var currentEnd = sorted.first().endMillis
        for (s in sorted.drop(1)) {
            if (s.startMillis <= currentEnd) {
                current += s
                if (s.endMillis > currentEnd) currentEnd = s.endMillis
            } else {
                groups += current
                current = mutableListOf(s)
                currentEnd = s.endMillis
            }
        }
        groups += current
        return groups
    }

    // ── Helpers ────────────────────────────────────────────────

    private fun materialise(
        deviceMac: String,
        deviceModel: String,
        startMs: Long,
        endMs: Long,
        startIso: String,
        endIso: String,
        phases: List<SleepPhase>,
        sdkWakeMinutes: Int = 0
    ): SleepSessionDoc {
        val deep = phases.filter { it.sleepType == 2 }.sumOf { it.durationSeconds } / 60
        val light = phases.filter { it.sleepType == 1 }.sumOf { it.durationSeconds } / 60
        val rem = phases.filter { it.sleepType == 3 }.sumOf { it.durationSeconds } / 60
        val phaseWake = phases.filter { it.sleepType == 4 }.sumOf { it.durationSeconds } / 60
        // Use SDK aggregate when phases don't contain awake entries
        val wake = if (phaseWake > 0) phaseWake else sdkWakeMinutes
        val total = deep + light + rem
        return SleepSessionDoc(
            sessionId = DocIds.sleepSession(deviceMac, startIso),
            deviceMac = deviceMac,
            deviceModel = deviceModel,
            startTimeIso = startIso,
            endTimeIso = endIso,
            startMillis = startMs,
            endMillis = endMs,
            phases = phases,
            deepSleepMinutes = deep,
            lightSleepMinutes = light,
            remMinutes = rem,
            wakeMinutes = wake,
            durationMinutes = total,
            deepSleepCount = phases.count { it.sleepType == 2 },
            lightSleepCount = phases.count { it.sleepType == 1 },
            wakeCount = phases.count { it.sleepType == 4 }
        )
    }

    private fun normalisePhases(phases: List<SleepPhase>): List<SleepPhase> =
        dedupePhases(phases)

    /** Dedupe by [SleepPhase.startTimestamp]; on conflict keep the longer phase. */
    private fun dedupePhases(phases: List<SleepPhase>): List<SleepPhase> {
        if (phases.isEmpty()) return emptyList()
        val byStart = LinkedHashMap<String, SleepPhase>()
        for (p in phases.sortedBy { it.startTimestamp }) {
            val existing = byStart[p.startTimestamp]
            if (existing == null || p.durationSeconds > existing.durationSeconds) {
                byStart[p.startTimestamp] = p
            }
        }
        return byStart.values.toList()
    }
}

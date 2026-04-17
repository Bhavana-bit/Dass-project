package com.sleepalfa.sleepalfa.data.ingest

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.sleepalfa.sleepalfa.extraction.models.SleepPhase
import com.sleepalfa.sleepalfa.extraction.models.SleepRecord
import kotlinx.coroutines.tasks.await

/**
 * Plan produced by [SleepSessionReconciler] for one ingest call.
 *
 *  - [sessionsToWrite]   canonical docs to upsert (merged across new+existing)
 *  - [sessionsToDelete]  existing doc ids whose state is entirely contained in
 *                        one of [sessionsToWrite] and must be removed so we
 *                        don't leave stale subcollections lying around.
 */
internal data class SessionPlan(
    val sessionsToWrite: List<SleepSessionDoc>,
    val sessionsToDelete: List<String>
)

/**
 * Deduplicates and merges sleep sessions against whatever already lives in
 * Firestore, preventing the temporal-overlap duplicates described in the
 * handoff:
 *
 *   1. Idempotent re-sync of the same night   \u2192 no-op (id collides).
 *   2. Same ring on two phones                \u2192 same MAC \u21d2 same id \u21d2 no-op.
 *   3. Mid-sleep sync followed by post-sleep  \u2192 two overlapping intervals,
 *      merged into one canonical doc; the earlier (shorter) doc is deleted.
 *   4. Phone-A records part-1, Phone-B part-2 \u2192 disjoint-but-touching
 *      intervals are merged into a single session (union of phases).
 */
internal class SleepSessionReconciler(
    private val db: FirebaseFirestore,
    private val uid: String
) {

    /**
     * Pre-load existing sessions within a ~day of the incoming set and emit
     * the write/delete plan.
     */
    suspend fun reconcile(incoming: List<SleepRecord>): SessionPlan {
        if (incoming.isEmpty()) return SessionPlan(emptyList(), emptyList())

        val built = incoming.mapNotNull(SleepSessionBuilder::fromRecord)
        if (built.isEmpty()) return SessionPlan(emptyList(), emptyList())

        val existing = loadOverlappingExisting(built)
        val all = built + existing
        val groups = SleepSessionBuilder.groupByOverlap(all)

        val toWrite = ArrayList<SleepSessionDoc>()
        val toDelete = ArrayList<String>()

        for (group in groups) {
            val merged = SleepSessionBuilder.merge(group)
            // Delete any group member whose id differs from the merged id:
            // their content now lives inside [merged].
            for (member in group) {
                if (member.sessionId != merged.sessionId && member in existing) {
                    toDelete += member.sessionId
                }
            }
            val wasAlreadyCanonical = existing.any {
                it.sessionId == merged.sessionId && it.matchesContentOf(merged)
            }
            if (!wasAlreadyCanonical) toWrite += merged
        }

        return SessionPlan(toWrite, toDelete.distinct())
    }

    // ── Existing-session lookup ────────────────────────────────

    /**
     * Query every session whose [startTimestamp] falls within ~36 h of any
     * incoming session's window. That's generous enough to cover transitive
     * overlaps without scanning the entire collection.
     */
    private suspend fun loadOverlappingExisting(
        incoming: List<SleepSessionDoc>
    ): List<SleepSessionDoc> {
        val earliestStart = incoming.minOf { it.startMillis } - SESSION_SEARCH_SLACK_MS
        val latestEnd = incoming.maxOf { it.endMillis } + SESSION_SEARCH_SLACK_MS
        val startTs = com.google.firebase.Timestamp(java.util.Date(earliestStart))
        val endTs = com.google.firebase.Timestamp(java.util.Date(latestEnd))

        val snaps = db.collection(FirestoreSchema.USERS).document(uid)
            .collection(FirestoreSchema.SLEEP_SESSIONS)
            .whereGreaterThanOrEqualTo(FirestoreSchema.FIELD_START_TS, startTs)
            .whereLessThanOrEqualTo(FirestoreSchema.FIELD_START_TS, endTs)
            .orderBy(FirestoreSchema.FIELD_START_TS, Query.Direction.ASCENDING)
            .get()
            .await()

        return snaps.documents.mapNotNull { fromFirestore(it.id, it.data ?: return@mapNotNull null) }
    }

    private fun fromFirestore(id: String, data: Map<String, Any?>): SleepSessionDoc? {
        val mac = data[FirestoreSchema.FIELD_DEVICE_MAC] as? String ?: return null
        val model = data[FirestoreSchema.FIELD_DEVICE_MODEL] as? String ?: ""
        val startIso = data[FirestoreSchema.FIELD_START_TIME] as? String ?: return null
        val endIso = data[FirestoreSchema.FIELD_END_TIME] as? String ?: startIso
        val startMs = TimestampParser.epochMillis(startIso) ?: return null
        val endMs = TimestampParser.epochMillis(endIso) ?: startMs
        val phases = (data["phases"] as? List<*>).orEmpty().mapNotNull { raw ->
            val m = raw as? Map<*, *> ?: return@mapNotNull null
            SleepPhase(
                startTimestamp = m["startTimestamp"] as? String ?: return@mapNotNull null,
                sleepType = (m["sleepType"] as? Number)?.toInt() ?: return@mapNotNull null,
                durationSeconds = (m["durationSeconds"] as? Number)?.toInt() ?: 0
            )
        }
        return SleepSessionDoc(
            sessionId = id,
            deviceMac = mac,
            deviceModel = model,
            startTimeIso = startIso,
            endTimeIso = endIso,
            startMillis = startMs,
            endMillis = endMs,
            phases = phases,
            deepSleepMinutes = (data["deepSleepMinutes"] as? Number)?.toInt() ?: 0,
            lightSleepMinutes = (data["lightSleepMinutes"] as? Number)?.toInt() ?: 0,
            remMinutes = (data["remMinutes"] as? Number)?.toInt() ?: 0,
            wakeMinutes = (data["wakeMinutes"] as? Number)?.toInt() ?: 0,
            // Writer persists total duration as "sleepDurationMinutes" (see FirestoreWriter.sessionToMap).
            durationMinutes = (data["sleepDurationMinutes"] as? Number)?.toInt() ?: 0,
            deepSleepCount = (data["deepSleepCount"] as? Number)?.toInt() ?: 0,
            lightSleepCount = (data["lightSleepCount"] as? Number)?.toInt() ?: 0,
            wakeCount = (data["wakeCount"] as? Number)?.toInt() ?: 0
        )
    }

    companion object {
        /** Extra window either side of the incoming set when looking up existing sessions. */
        private const val SESSION_SEARCH_SLACK_MS = 36L * 60 * 60 * 1000
    }
}

// Extension: treat two sessions as content-equal when bounds + phase count + durations agree.
private fun SleepSessionDoc.matchesContentOf(other: SleepSessionDoc): Boolean =
    startMillis == other.startMillis &&
        endMillis == other.endMillis &&
        phases.size == other.phases.size &&
        durationMinutes == other.durationMinutes

package com.sleepalfa.sleepalfa.data.ingest

import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.WriteBatch
import kotlinx.coroutines.tasks.await

/**
 * Commits a reconciled ingest plan to Firestore.
 *
 * Delete-before-write semantics for sleep sessions: superseded docs (and
 * their biometric subcollections) are removed first, then the canonical
 * replacement is written. Batch size is capped below Firestore's 500-op
 * limit.
 */
internal class FirestoreWriter(
    private val db: FirebaseFirestore,
    private val uid: String,
    private val mapper: SampleMapper
) {

    /**
     * @return `true` when every chunked batch committed successfully.
     */
    suspend fun apply(
        plan: SessionPlan,
        routed: RoutedBiometrics,
        activity: List<com.sleepalfa.sleepalfa.extraction.models.HealthRecord>,
        syncSessionId: String
    ): Boolean {
        val userDoc = db.collection(FirestoreSchema.USERS).document(uid)
        val allOps = buildOps(userDoc, plan, routed, activity, syncSessionId)
        if (allOps.isEmpty()) return true

        var ok = true
        for (chunk in allOps.chunked(BATCH_LIMIT)) {
            ok = commit(chunk) && ok
        }
        return ok
    }

    // ── Operation planning ─────────────────────────────────────

    private fun buildOps(
        userDoc: com.google.firebase.firestore.DocumentReference,
        plan: SessionPlan,
        routed: RoutedBiometrics,
        activity: List<com.sleepalfa.sleepalfa.extraction.models.HealthRecord>,
        syncSessionId: String
    ): List<BatchOp> {
        val ops = ArrayList<BatchOp>()

        // 1. Delete superseded sleep sessions (and their biometrics subcollection).
        // Subcollections must be cleared explicitly: Firestore does not cascade.
        //   (Handled via separate deep-delete helper below since batch can't
        //    enumerate a subcollection.)

        // 2. Delete stale flat biometrics that are about to become in-session.
        for (id in routed.flatIdsToDelete) {
            ops += BatchOp.Delete(
                userDoc.collection(FirestoreSchema.BIOMETRICS).document(id)
            )
        }

        // 3. Upsert canonical sleep-session docs.
        for (s in plan.sessionsToWrite) {
            val ref = userDoc.collection(FirestoreSchema.SLEEP_SESSIONS).document(s.sessionId)
            ops += BatchOp.Set(ref, sessionToMap(s, syncSessionId))
        }

        // 4. Upsert biometric samples at their final destinations.
        for (route in routed.routes) {
            val sessionId: String?
            val ref = when (route) {
                is BiometricRoute.InSession -> {
                    sessionId = route.sleepSessionId
                    userDoc.collection(FirestoreSchema.SLEEP_SESSIONS).document(route.sleepSessionId)
                        .collection(FirestoreSchema.BIOMETRICS).document(route.docId)
                }
                is BiometricRoute.Flat -> {
                    sessionId = null
                    userDoc.collection(FirestoreSchema.BIOMETRICS).document(route.docId)
                }
            }
            ops += BatchOp.Set(ref, mapper.biometric(route.record, sessionId))
        }

        // 5. Upsert activity records (always flat).
        for (rec in activity) {
            val id = DocIds.sample(rec.metricType.name, rec.collectionTime, rec.deviceMac)
            val ref = userDoc.collection(FirestoreSchema.ACTIVITY_RECORDS).document(id)
            ops += BatchOp.Set(ref, mapper.activity(rec))
        }

        return ops
    }

    /**
     * Recursively deletes a sleep-session doc plus its biometrics
     * subcollection.  Called once per id in [plan.sessionsToDelete]; safe to
     * invoke outside the write-batch flow.
     */
    suspend fun deepDeleteSessions(sessionIds: List<String>) {
        if (sessionIds.isEmpty()) return
        val userDoc = db.collection(FirestoreSchema.USERS).document(uid)

        for (id in sessionIds) {
            val sessionRef = userDoc.collection(FirestoreSchema.SLEEP_SESSIONS).document(id)
            // Clear biometrics subcollection in batches.
            val children = sessionRef.collection(FirestoreSchema.BIOMETRICS).get().await()
            for (child in children.documents.chunked(BATCH_LIMIT)) {
                val b = db.batch()
                child.forEach { b.delete(it.reference) }
                b.commit().await()
            }
            sessionRef.delete().await()
        }
    }

    // ── Mapping ────────────────────────────────────────────────

    private fun sessionToMap(s: SleepSessionDoc, syncSessionId: String): Map<String, Any?> {
        val startTs = TimestampParser.parse(s.startTimeIso) ?: Timestamp(java.util.Date(s.startMillis))
        val endTs = TimestampParser.parse(s.endTimeIso) ?: Timestamp(java.util.Date(s.endMillis))
        return mapOf(
            "sessionId" to s.sessionId,
            FirestoreSchema.FIELD_START_TIME to s.startTimeIso,
            FirestoreSchema.FIELD_END_TIME to s.endTimeIso,
            FirestoreSchema.FIELD_START_TS to startTs,
            FirestoreSchema.FIELD_END_TS to endTs,
            FirestoreSchema.FIELD_START_DATE to TimestampParser.dateOf(s.startTimeIso),
            FirestoreSchema.FIELD_END_DATE to TimestampParser.dateOf(s.endTimeIso),
            // `sleepDurationMinutes` is the historical field name the UI + scorer read.
            "sleepDurationMinutes" to s.durationMinutes,
            "deepSleepMinutes" to s.deepSleepMinutes,
            "lightSleepMinutes" to s.lightSleepMinutes,
            "remMinutes" to s.remMinutes,
            "wakeMinutes" to s.wakeMinutes,
            "deepSleepCount" to s.deepSleepCount,
            "lightSleepCount" to s.lightSleepCount,
            "wakeCount" to s.wakeCount,
            "phases" to s.phases.map {
                mapOf(
                    "startTimestamp" to it.startTimestamp,
                    "sleepType" to it.sleepType,
                    "sleepTypeLabel" to it.sleepTypeLabel,
                    "durationSeconds" to it.durationSeconds
                )
            },
            FirestoreSchema.FIELD_DEVICE_MAC to s.deviceMac,
            FirestoreSchema.FIELD_DEVICE_MODEL to s.deviceModel,
            FirestoreSchema.FIELD_USER_ID to uid,
            FirestoreSchema.FIELD_SYNC_SESSION_ID to syncSessionId,
            FirestoreSchema.FIELD_SCHEMA_VERSION to FirestoreSchema.SCHEMA_VERSION,
            FirestoreSchema.FIELD_UPDATED_AT to FieldValue.serverTimestamp(),
            FirestoreSchema.FIELD_CREATED_AT to FieldValue.serverTimestamp()
        )
    }

    // ── Batch primitives ───────────────────────────────────────

    private sealed class BatchOp {
        abstract val ref: com.google.firebase.firestore.DocumentReference
        data class Set(
            override val ref: com.google.firebase.firestore.DocumentReference,
            val data: Map<String, Any?>
        ) : BatchOp()

        data class Delete(
            override val ref: com.google.firebase.firestore.DocumentReference
        ) : BatchOp()
    }

    private suspend fun commit(ops: List<BatchOp>): Boolean = try {
        val b: WriteBatch = db.batch()
        for (op in ops) when (op) {
            is BatchOp.Set -> b.set(op.ref, op.data)
            is BatchOp.Delete -> b.delete(op.ref)
        }
        b.commit().await()
        true
    } catch (_: Exception) {
        false
    }

    companion object {
        private const val BATCH_LIMIT = 400
    }
}

package com.sleepalfa.sleepalfa.data.ingest

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.sleepalfa.sleepalfa.extraction.models.HealthRecord

/** Summary of a single ingest run, for logging / UI hooks. */
internal data class IngestResult(
    val sessionsWritten: Int,
    val sessionsDeleted: Int,
    val biometricsInSession: Int,
    val biometricsFlat: Int,
    val activityRecords: Int,
    val flatBiometricsReparented: Int,
    val success: Boolean
)

/**
 * Orchestrates the full ingest pipeline for one BLE sync:
 *
 *   partition \u2192 reconcile sleep \u2192 route biometrics \u2192 write
 *
 * Each stage is a separate collaborator so this class is trivial to test in
 * isolation (DIP: depends on ctor-injected components, not concrete Firestore).
 */
internal class HealthIngestPipeline(
    private val db: FirebaseFirestore,
    private val uid: String,
    private val partitioner: RecordPartitioner = RecordPartitioner(),
    private val reconcilerFactory: (FirebaseFirestore, String) -> SleepSessionReconciler =
        ::SleepSessionReconciler,
    private val routerFactory: (FirebaseFirestore, String) -> BiometricRouter =
        ::BiometricRouter
) {

    suspend fun ingest(
        records: List<HealthRecord>,
        syncSessionId: String
    ): IngestResult {
        if (records.isEmpty()) {
            return IngestResult(0, 0, 0, 0, 0, 0, success = true)
        }

        val partition = partitioner.partition(records)

        val reconciler = reconcilerFactory(db, uid)
        val plan = reconciler.reconcile(partition.sleep)

        // Final set of sessions after the plan commits = existing sessions we
        // did NOT delete, plus every session we are about to write.
        val finalSessions = plan.sessionsToWrite

        val router = routerFactory(db, uid)
        val routed = router.route(finalSessions, partition.biometrics)

        val mapper = SampleMapper(
            userId = uid,
            syncSessionId = syncSessionId,
            uploadedAt = FieldValue.serverTimestamp()
        )
        val writer = FirestoreWriter(db, uid, mapper)

        // Clear superseded sessions + subcollections *before* writing the
        // merged replacement, so no orphan biometric docs linger.
        writer.deepDeleteSessions(plan.sessionsToDelete)

        val ok = writer.apply(plan, routed, partition.activity, syncSessionId)

        val inSessionCount = routed.routes.count { it is BiometricRoute.InSession }
        val flatCount = routed.routes.count { it is BiometricRoute.Flat }

        return IngestResult(
            sessionsWritten = plan.sessionsToWrite.size,
            sessionsDeleted = plan.sessionsToDelete.size,
            biometricsInSession = inSessionCount,
            biometricsFlat = flatCount,
            activityRecords = partition.activity.size,
            flatBiometricsReparented = routed.flatIdsToDelete.size,
            success = ok
        )
    }
}

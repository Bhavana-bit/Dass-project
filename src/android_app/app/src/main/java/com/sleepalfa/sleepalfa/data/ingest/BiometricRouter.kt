package com.sleepalfa.sleepalfa.data.ingest

import com.google.firebase.firestore.FirebaseFirestore
import com.sleepalfa.sleepalfa.extraction.models.HealthRecord
import kotlinx.coroutines.tasks.await

/**
 * A biometric sample's final destination after routing.
 */
internal sealed class BiometricRoute {
    abstract val docId: String
    abstract val record: HealthRecord

    /** Lives under `sleepSessions/{sid}/biometrics/{docId}`. */
    data class InSession(
        override val docId: String,
        override val record: HealthRecord,
        val sleepSessionId: String
    ) : BiometricRoute()

    /** Lives under `biometrics/{docId}`. */
    data class Flat(
        override val docId: String,
        override val record: HealthRecord
    ) : BiometricRoute()
}

/**
 * Result of routing. [flatIdsToDelete] exists for the rare case where an
 * earlier sync wrote a sample to the flat collection because no session then
 * covered that time, and a later sync has now introduced a session that
 * swallows the sample \u2014 the flat copy must be cleared to keep the two
 * collections disjoint.
 */
internal data class RoutedBiometrics(
    val routes: List<BiometricRoute>,
    val flatIdsToDelete: List<String>
)

/**
 * Classifies each incoming biometric into in-session vs flat storage, then
 * (optionally) queries Firestore's existing flat biometrics that fall inside
 * any newly-created session window and marks them for re-parenting.
 */
internal class BiometricRouter(
    private val db: FirebaseFirestore,
    private val uid: String
) {

    /**
     * @param finalSessions every session that will exist after the writer
     *                      commits the plan (both new and pre-existing).
     * @param incoming      biometric samples from this ingest call.
     */
    suspend fun route(
        finalSessions: List<SleepSessionDoc>,
        incoming: List<HealthRecord>
    ): RoutedBiometrics {
        val sessionsByStart = finalSessions.sortedBy { it.startMillis }

        val routes = incoming.map { record ->
            val docId = DocIds.sample(record.metricType.name, record.collectionTime, record.deviceMac)
            val ms = TimestampParser.epochMillis(record.collectionTime)
            val owning = if (ms != null) findOwner(sessionsByStart, ms) else null
            if (owning != null) {
                BiometricRoute.InSession(docId, record, owning.sessionId)
            } else {
                BiometricRoute.Flat(docId, record)
            }
        }

        // Re-parent previously-flat samples that a new session now covers.
        val flatIdsToDelete = reparentingCandidates(finalSessions, routes)

        return RoutedBiometrics(routes, flatIdsToDelete)
    }

    private fun findOwner(sessions: List<SleepSessionDoc>, millis: Long): SleepSessionDoc? =
        sessions.firstOrNull { it.contains(millis) }

    /**
     * Any id that is about to be written in-session but is also present in
     * the flat `biometrics` collection should be removed from flat so the two
     * collections stay disjoint.
     */
    private suspend fun reparentingCandidates(
        sessions: List<SleepSessionDoc>,
        routes: List<BiometricRoute>
    ): List<String> {
        val toCheck = routes.filterIsInstance<BiometricRoute.InSession>()
            .map { it.docId }
            .toSet()
        if (toCheck.isEmpty() || sessions.isEmpty()) return emptyList()

        // Fan-out is bounded by `toCheck.size`; Firestore has no exists-check
        // batch API, so we do per-id fetches. In practice N << a few dozen.
        val results = ArrayList<String>(toCheck.size)
        val flat = db.collection(FirestoreSchema.USERS).document(uid)
            .collection(FirestoreSchema.BIOMETRICS)
        for (id in toCheck) {
            val snap = flat.document(id).get().await()
            if (snap.exists()) results += id
        }
        return results
    }
}

package com.sleepalfa.sleepalfa.data.ingest

import com.google.firebase.Timestamp
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Deterministic document-id helpers.
 *
 * All ids are SHA-256 hex prefixes so that re-syncing the exact same reading
 * (from the same device) converges to the same Firestore doc \u2014 this is the
 * first line of defence against duplication.
 */
internal object DocIds {

    private const val ID_LEN = 24

    /** Biometric / activity sample id. Same MAC + time + metric always collides. */
    fun sample(metric: String, collectionTime: String, deviceMac: String): String =
        hashPrefix("$metric|$collectionTime|$deviceMac")

    /**
     * Sleep-session id keyed by device MAC + earliest start time of the
     * merged interval. Syncing the same night twice (even after extension)
     * converges to the same id as long as the earliest start is stable.
     */
    fun sleepSession(deviceMac: String, earliestStartTime: String): String =
        hashPrefix("SLEEP_SESSION|$deviceMac|$earliestStartTime")

    private fun hashPrefix(raw: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(ID_LEN)
}

/**
 * Parse ISO-like strings emitted by the ring SDK into Firestore [Timestamp]s.
 * Accepts the handful of formats the SDK actually produces.
 */
internal object TimestampParser {

    private val FORMATS = arrayOf(
        "yyyy-MM-dd'T'HH:mm:ssZ",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd HH:mm:ss"
    )

    /** @return a [Timestamp] or null when every format fails. */
    fun parse(iso: String): Timestamp? {
        if (iso.isBlank()) return null
        for (pattern in FORMATS) {
            try {
                val f = SimpleDateFormat(pattern, Locale.US)
                if (!pattern.contains("Z") && !pattern.contains("X")) {
                    f.timeZone = TimeZone.getTimeZone("UTC")
                }
                val d = f.parse(iso) ?: continue
                return Timestamp(d)
            } catch (_: Exception) { /* try next */ }
        }
        return null
    }

    /** Milliseconds since epoch for [iso], or null on parse failure. */
    fun epochMillis(iso: String): Long? = parse(iso)?.toDate()?.time

    /** YYYY-MM-DD prefix of [iso] (the local part before 'T'). */
    fun dateOf(iso: String): String = iso.take(10)
}

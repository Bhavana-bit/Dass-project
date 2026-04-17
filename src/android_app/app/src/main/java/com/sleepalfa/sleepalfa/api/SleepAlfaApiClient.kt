package com.sleepalfa.sleepalfa.api

import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Lightweight HTTP client for the SleepAlfa analysis backend.
 *
 * Every request carries two tokens:
 *  1. Firebase ID token (`Authorization: Bearer …`) — identifies the user.
 *  2. Firebase App Check token (`X-Firebase-AppCheck: …`) — proves the
 *     request comes from the genuine app on an untampered device.
 *
 * The backend never receives raw health data; it fetches it from Firestore
 * server-side using the authenticated UID.
 */
class SleepAlfaApiClient(private val baseUrl: String) {

    // ── Public API ──────────────────────────────────────────────

    /**
     * Request a sleep score for the given ISO date (YYYY-MM-DD).
     * Returns a pair of (score, grade) or `null` on failure.
     */
    suspend fun getSleepScore(date: String? = null): Pair<Int, String>? {
        val body = JSONObject()
        if (date != null) body.put("date", date)

        val json = post("/api/v1/sleep-score", body) ?: return null
        return json.optInt("score", -1) to json.optString("grade", "")
    }

    /**
     * Request a disorder screening.
     */
    suspend fun getScreening(
        type: String = "all",
        lookbackDays: Int = 14
    ): JSONObject? {
        val body = JSONObject().apply {
            put("screeningType", type)
            put("lookbackDays", lookbackDays)
        }
        return post("/api/v1/screening", body)
    }

    /**
     * Generate an on-demand report.
     */
    suspend fun generateReport(lookbackDays: Int = 14): JSONObject? {
        val body = JSONObject().put("lookbackDays", lookbackDays)
        return post("/api/v1/reports/generate", body)
    }

    /**
     * List the user's existing reports.
     * Returns a JSONArray since the backend responds with a list.
     */
    suspend fun listReports(): JSONArray? = getArray("/api/v1/reports")

    /**
     * Fetch a single report by ID.
     */
    suspend fun getReport(reportId: String): JSONObject? =
        get("/api/v1/reports/$reportId")

    /**
     * Batch-compute (or retrieve cached) sleep scores for up to 7 dates.
     * Returns a list of (date, score, grade) triples, or null on failure.
     */
    suspend fun batchSleepScore(dates: List<String>): List<Triple<String, Int, String>>? {
        val body = JSONObject().put("dates", JSONArray(dates))
        val json = post("/api/v1/sleep-score/batch", body) ?: return null
        val arr = json.optJSONArray("scores") ?: return null
        return (0 until arr.length()).map { i ->
            val item = arr.getJSONObject(i)
            Triple(item.getString("date"), item.getInt("score"), item.getString("grade"))
        }
    }

    // ── Internals ───────────────────────────────────────────────

    private suspend fun getTokens(): Pair<String, String?>? = withContext(Dispatchers.IO) {
        val user = FirebaseAuth.getInstance().currentUser ?: return@withContext null
        val idToken = user.getIdToken(false).await().token ?: return@withContext null
        val appCheckToken = try {
            FirebaseAppCheck.getInstance()
                .getAppCheckToken(false)
                .await()
                .token
        } catch (_: Exception) {
            null // App Check may not be configured yet during development
        }
        idToken to appCheckToken
    }

    private suspend fun post(path: String, body: JSONObject): JSONObject? =
        request("POST", path, body.toString())

    private suspend fun get(path: String): JSONObject? =
        request("GET", path, null)

    private suspend fun getArray(path: String): JSONArray? =
        requestArray("GET", path, null)

    private suspend fun request(
        method: String,
        path: String,
        body: String?
    ): JSONObject? = withContext(Dispatchers.IO) {
        val tokens = getTokens() ?: return@withContext null
        val url = URL("$baseUrl$path")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            setRequestProperty("Authorization", "Bearer ${tokens.first}")
            tokens.second?.let { setRequestProperty("X-Firebase-AppCheck", it) }
            setRequestProperty("Content-Type", "application/json")
            connectTimeout = 15_000
            readTimeout = 30_000
            if (body != null) {
                doOutput = true
                outputStream.bufferedWriter().use { it.write(body) }
            }
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) return@withContext null
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            JSONObject(text)
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun requestArray(
        method: String,
        path: String,
        body: String?
    ): JSONArray? = withContext(Dispatchers.IO) {
        val tokens = getTokens() ?: return@withContext null
        val url = URL("$baseUrl$path")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            setRequestProperty("Authorization", "Bearer ${tokens.first}")
            tokens.second?.let { setRequestProperty("X-Firebase-AppCheck", it) }
            setRequestProperty("Content-Type", "application/json")
            connectTimeout = 15_000
            readTimeout = 30_000
            if (body != null) {
                doOutput = true
                outputStream.bufferedWriter().use { it.write(body) }
            }
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) return@withContext null
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            JSONArray(text)
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }
}

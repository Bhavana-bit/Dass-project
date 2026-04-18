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
 * HTTP client for the SleepAlfa backend. Every request is signed with a
 * Firebase ID token (user identity) and an App Check token (app integrity).
 * Some endpoints read from Firestore directly, while others accept a derived
 * payload from the device for analysis.
 */
class SleepAlfaApiClient(private val baseUrl: String) {

    private data class Tokens(val id: String, val appCheck: String?)

    // ── Public API ──────────────────────────────────────────────

    /** Sleep score for [date] (YYYY-MM-DD, or today if null) as (score, grade). */
    suspend fun getSleepScore(date: String? = null): Pair<Int, String>? {
        val body = JSONObject().apply { date?.let { put("date", it) } }
        val json = postJson("/api/v1/sleep-score", body) ?: return null
        return json.optInt("score", -1) to json.optString("grade", "")
    }

    /** Run a sleep-disorder screening over the last [lookbackDays]. */
    suspend fun getScreening(
        type: String = "all",
        lookbackDays: Int = 14
    ): JSONObject? {
        val body = JSONObject().apply {
            put("screeningType", type)
            put("lookbackDays", lookbackDays)
        }
        return postJson("/api/v1/screening", body)
    }

    /** Generate a fresh report over the last [lookbackDays]. */
    suspend fun generateReport(lookbackDays: Int = 14): JSONObject? =
        postJson("/api/v1/reports/generate", JSONObject().put("lookbackDays", lookbackDays))

    /** List the user's reports. */
    suspend fun listReports(): JSONArray? = getJsonArray("/api/v1/reports")

    /** Fetch one report by id. */
    suspend fun getReport(reportId: String): JSONObject? = getJson("/api/v1/reports/$reportId")

    /** Generate sleep insights from the supplied nightly metrics and history. */
    suspend fun getInsights(
        data: JSONObject,
        sleepRecord: JSONObject,
        history: JSONArray
    ): JSONObject? {
        val body = JSONObject().apply {
            put("data", data)
            put("sleepRecord", sleepRecord)
            put("history", history)
        }
        return postJson("/api/v1/insights", body)
    }

    /**
     * Batch-compute (or retrieve cached) sleep scores for up to 7 dates.
     * Returns a list of (date, score, grade) triples, or null on failure.
     */
    suspend fun batchSleepScore(dates: List<String>): List<Triple<String, Int, String>>? {
        val body = JSONObject().put("dates", JSONArray(dates))
        val json = postJson("/api/v1/sleep-score/batch", body) ?: return null
        val arr = json.optJSONArray("scores") ?: return null
        return (0 until arr.length()).map { i ->
            val item = arr.getJSONObject(i)
            Triple(item.getString("date"), item.getInt("score"), item.getString("grade"))
        }
    }

    // ── Verb-typed helpers ──────────────────────────────────────

    private suspend fun postJson(path: String, body: JSONObject): JSONObject? =
        executeRaw("POST", path, body.toString())?.let(::safeJsonObject)

    private suspend fun getJson(path: String): JSONObject? =
        executeRaw("GET", path, null)?.let(::safeJsonObject)

    private suspend fun getJsonArray(path: String): JSONArray? =
        executeRaw("GET", path, null)?.let(::safeJsonArray)

    // ── Transport ───────────────────────────────────────────────

    /** Sole point of HTTP I/O. Returns the 2xx response body or null. */
    private suspend fun executeRaw(
        method: String,
        path: String,
        body: String?
    ): String? = withContext(Dispatchers.IO) {
        val tokens = fetchTokens() ?: return@withContext null
        val conn = openConnection(path, method, tokens).also { attachBody(it, body) }
        try {
            if (conn.responseCode !in 200..299) return@withContext null
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun openConnection(path: String, method: String, tokens: Tokens): HttpURLConnection {
        val url = URL("$baseUrl$path")
        return (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            setRequestProperty("Authorization", "Bearer ${tokens.id}")
            tokens.appCheck?.let { setRequestProperty("X-Firebase-AppCheck", it) }
            setRequestProperty("Content-Type", "application/json")
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
        }
    }

    private fun attachBody(conn: HttpURLConnection, body: String?) {
        if (body == null) return
        conn.doOutput = true
        conn.outputStream.bufferedWriter().use { it.write(body) }
    }

    private suspend fun fetchTokens(): Tokens? = withContext(Dispatchers.IO) {
        val user = FirebaseAuth.getInstance().currentUser ?: return@withContext null
        val idToken = user.getIdToken(false).await().token ?: return@withContext null
        val appCheckToken = runCatching {
            FirebaseAppCheck.getInstance().getAppCheckToken(false).await().token
        }.getOrNull()
        Tokens(idToken, appCheckToken)
    }

    private fun safeJsonObject(text: String): JSONObject? =
        runCatching { JSONObject(text) }.getOrNull()

    private fun safeJsonArray(text: String): JSONArray? =
        runCatching { JSONArray(text) }.getOrNull()

    companion object {
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
    }
}

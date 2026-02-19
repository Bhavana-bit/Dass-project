package com.sleepalfa.sleepalfa.extraction.sleepring

import com.sleepalfa.sleepalfa.extraction.DataExtractionResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * Low-level HTTP client for the Yucheng Open API.
 *
 * Uses [java.net.HttpURLConnection] so that no extra dependencies
 * (OkHttp, Retrofit, etc.) are required.  All calls are suspending
 * and run on [Dispatchers.IO].
 */
class SleepRingApiClient(private val config: SleepRingConfig) {

    // ── Token management ──────────────────────────────────────────

    @Volatile
    private var accessToken: String? = null

    @Volatile
    private var tokenExpiresAt: Long = 0L // epoch millis

    /**
     * Fetch (or re-use) a valid access token.
     * Tokens are cached for their full lifetime minus a 60-second safety margin.
     */
    suspend fun ensureToken(): DataExtractionResult<String> {
        accessToken?.let { token ->
            if (System.currentTimeMillis() < tokenExpiresAt) {
                return DataExtractionResult.Success(token)
            }
        }
        return fetchToken()
    }

    fun hasValidToken(): Boolean =
        accessToken != null && System.currentTimeMillis() < tokenExpiresAt

    private suspend fun fetchToken(): DataExtractionResult<String> {
        return when (val result = httpGet(config.tokenUrl)) {
            is DataExtractionResult.Success -> {
                val json = result.data
                val code = json.optInt("code", -1)
                if (code != 0) {
                    return DataExtractionResult.Error(
                        code = code,
                        message = json.optString("message", "Token request failed")
                    )
                }
                val data = json.optJSONObject("data")
                    ?: return DataExtractionResult.Error(message = "Token response missing 'data'")
                val token = data.optString("accessToken", "")
                val expiresIn = data.optLong("expiresIn", 7200)
                if (token.isBlank()) {
                    return DataExtractionResult.Error(message = "Token response has empty accessToken")
                }
                accessToken = token
                // Expire 60 s early to avoid edge-of-expiry failures
                tokenExpiresAt = System.currentTimeMillis() + (expiresIn - 60) * 1000
                DataExtractionResult.Success(token)
            }
            is DataExtractionResult.Error -> result
        }
    }

    // ── Generic GET ─────────────────────────────────────────────

    /**
     * Execute a GET request and parse the body as [JSONObject].
     */
    suspend fun httpGet(url: String): DataExtractionResult<JSONObject> =
        withContext(Dispatchers.IO) {
            try {
                val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    setRequestProperty("Accept", "application/json")
                }
                try {
                    val responseCode = connection.responseCode
                    val stream = if (responseCode in 200..299) {
                        connection.inputStream
                    } else {
                        connection.errorStream ?: connection.inputStream
                    }
                    val body = BufferedReader(InputStreamReader(stream)).use { it.readText() }

                    if (responseCode !in 200..299) {
                        return@withContext DataExtractionResult.Error(
                            code = responseCode,
                            message = "HTTP $responseCode: $body"
                        )
                    }
                    DataExtractionResult.Success(JSONObject(body))
                } finally {
                    connection.disconnect()
                }
            } catch (e: Exception) {
                DataExtractionResult.Error(
                    message = "Network request failed: ${e.message}",
                    cause = e
                )
            }
        }

    // ── Paginated health-metric fetch ───────────────────────────

    /**
     * Fetch a single page of a health-metric resource (30-day batch).
     * Returns the raw [JSONArray] of record objects plus the last record ID
     * for cursor-based pagination.
     */
    suspend fun fetchHealthMetricBatch(
        resource: String,
        latestId: String? = null,
        deviceModel: String? = null
    ): DataExtractionResult<PagedResponse> {
        val tokenResult = ensureToken()
        if (tokenResult is DataExtractionResult.Error) return tokenResult as DataExtractionResult<PagedResponse>
        val token = (tokenResult as DataExtractionResult.Success).data

        val url = config.batchUrl(resource, token, latestId, deviceModel)
        return parsePaged(httpGet(url))
    }

    /**
     * Fetch a single page of a health-metric resource scoped to a user.
     */
    suspend fun fetchHealthMetricByUser(
        resource: String,
        userId: String,
        latestId: String? = null
    ): DataExtractionResult<PagedResponse> {
        val tokenResult = ensureToken()
        if (tokenResult is DataExtractionResult.Error) return tokenResult as DataExtractionResult<PagedResponse>
        val token = (tokenResult as DataExtractionResult.Success).data

        val url = config.userMetricUrl(resource, token, userId, latestId)
        return parsePaged(httpGet(url))
    }

    /**
     * Fetch a single page of a health-metric resource scoped to a device.
     */
    suspend fun fetchHealthMetricByDevice(
        resource: String,
        deviceId: String? = null,
        deviceMac: String? = null,
        latestId: String? = null
    ): DataExtractionResult<PagedResponse> {
        val tokenResult = ensureToken()
        if (tokenResult is DataExtractionResult.Error) return tokenResult as DataExtractionResult<PagedResponse>
        val token = (tokenResult as DataExtractionResult.Success).data

        val url = config.deviceMetricUrl(resource, token, deviceId, deviceMac, latestId)
        return parsePaged(httpGet(url))
    }

    // ── Device / user metadata ──────────────────────────────────

    suspend fun fetchDeviceList(
        latestId: String? = null,
        deviceModel: String? = null
    ): DataExtractionResult<PagedResponse> {
        val tokenResult = ensureToken()
        if (tokenResult is DataExtractionResult.Error) return tokenResult as DataExtractionResult<PagedResponse>
        val token = (tokenResult as DataExtractionResult.Success).data

        val url = config.deviceListUrl(token, latestId, deviceModel)
        return parsePaged(httpGet(url))
    }

    suspend fun fetchDeviceModelList(): DataExtractionResult<JSONArray> {
        val tokenResult = ensureToken()
        if (tokenResult is DataExtractionResult.Error) return tokenResult as DataExtractionResult<JSONArray>
        val token = (tokenResult as DataExtractionResult.Success).data

        val url = config.deviceModelListUrl(token)
        return when (val result = httpGet(url)) {
            is DataExtractionResult.Success -> {
                val json = result.data
                val code = json.optInt("code", -1)
                if (code != 0) {
                    DataExtractionResult.Error(code = code, message = json.optString("message"))
                } else {
                    DataExtractionResult.Success(json.optJSONArray("data") ?: JSONArray())
                }
            }
            is DataExtractionResult.Error -> result
        }
    }

    suspend fun fetchUserList(
        page: Int = 1,
        deviceModel: String? = null
    ): DataExtractionResult<PagedResponse> {
        val tokenResult = ensureToken()
        if (tokenResult is DataExtractionResult.Error) return tokenResult as DataExtractionResult<PagedResponse>
        val token = (tokenResult as DataExtractionResult.Success).data

        val url = config.userListUrl(token, page, deviceModel)
        return parsePaged(httpGet(url))
    }

    // ── Helpers ─────────────────────────────────────────────────

    /** Standard response envelope → paged array. */
    private fun parsePaged(
        httpResult: DataExtractionResult<JSONObject>
    ): DataExtractionResult<PagedResponse> {
        return when (httpResult) {
            is DataExtractionResult.Success -> {
                val json = httpResult.data
                val code = json.optInt("code", -1)
                if (code != 0) {
                    DataExtractionResult.Error(
                        code = code,
                        message = json.optString("message", "API error")
                    )
                } else {
                    val dataArray = json.optJSONArray("data") ?: JSONArray()
                    DataExtractionResult.Success(
                        PagedResponse(
                            records = dataArray,
                            count = dataArray.length()
                        )
                    )
                }
            }
            is DataExtractionResult.Error -> httpResult
        }
    }

    /**
     * Raw paged response carrying the JSON array of records.
     */
    data class PagedResponse(
        val records: JSONArray,
        val count: Int
    )
}

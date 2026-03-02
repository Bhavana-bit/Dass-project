package com.sleepalfa.sleepalfa.extraction.sleepring

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.yucheng.ycbtsdk.Constants
import com.yucheng.ycbtsdk.YCBTClient
import com.yucheng.ycbtsdk.response.BleDataResponse
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Extracts all available health history data from a connected YCBT ring
 * over Bluetooth and returns it as a single JSON string.
 *
 * This replaces the old cloud-based [SleepRingDataExtractor] — data is
 * now pulled directly from the ring's on-device storage via the YCBT SDK.
 *
 * Usage:
 * ```
 * val extractor = RingBleDataExtractor(context)
 * extractor.initSdk()
 * // … connect via YCBTClient …
 * val json = extractor.extractAllHistoryAsJson()
 * ```
 */
class RingBleDataExtractor(private val context: Context) {

    companion object {
        private const val TAG = "RingBleDataExtractor"
        /** Per-history-type timeout (ms). */
        private const val HISTORY_TIMEOUT_MS = 30_000L
    }

    val gson: Gson = GsonBuilder().setPrettyPrinting().create()

    // ── SDK initialisation ──────────────────────────────────────

    /**
     * Must be called once before any SDK interaction.
     * Safe to call multiple times — the SDK handles re-init internally.
     */
    fun initSdk() {
        YCBTClient.initClient(context, false)
        // Disable the SDK's built-in OTA / DFU to keep things simple
        YCBTClient.deviceToApp(null)
        Log.i(TAG, "YCBT SDK initialised")
    }

    // ── Full extraction ─────────────────────────────────────────

    /**
     * Sequentially fetches every supported history data type from the
     * connected ring and returns a pretty-printed JSON string containing
     * all of them.
     *
     * The ring **must** already be connected via [YCBTClient.connectBle]
     * before calling this method.
     *
     * @return a JSON string with keys for each data category.
     */
    suspend fun extractAllHistoryAsJson(): String {
        val payload = mutableMapOf<String, Any?>()

        payload["extraction_timestamp"] = SimpleDateFormat(
            "yyyy-MM-dd'T'HH:mm:ssZ", Locale.US
        ).format(Date())

        // 1. Sport history
        payload["sport"] = fetchHistory(
            Constants.DATATYPE.Health_HistorySport, "sport"
        )

        // 2. Sleep history
        payload["sleep"] = fetchHistory(
            Constants.DATATYPE.Health_HistorySleep, "sleep"
        )

        // 3. Heart rate history
        payload["heart_rate"] = fetchHistory(
            Constants.DATATYPE.Health_HistoryHeart, "heart_rate"
        )

        // 4. Blood pressure history
        payload["blood_pressure"] = fetchHistory(
            Constants.DATATYPE.Health_HistoryBlood, "blood_pressure"
        )

        // 5. Composite data (SpO2, respiration, temp, blood sugar, HRV)
        payload["composite"] = fetchHistory(
            Constants.DATATYPE.Health_HistoryAll, "composite"
        )

        // 6. Comprehensive measurement data (blood lipids, uric acid, ketones)
        payload["comprehensive"] = fetchHistory(
            Constants.DATATYPE.Health_HistoryComprehensiveMeasureData, "comprehensive"
        )

        // 7. Body / pressure data (stress, HRV, sympathetic, VO2max)
        payload["body_pressure"] = fetchHistory(
            Constants.DATATYPE.Health_History_Body_Data, "body_pressure"
        )

        return gson.toJson(payload)
    }

    // ── Per-type history fetch ───────────────────────────────────

    /**
     * Wraps [YCBTClient.healthHistoryData] in a coroutine-friendly
     * suspend call with a timeout.
     *
     * @param dataType one of the `Constants.DATATYPE.Health_History*` values
     * @param label    human-readable label for logging
     * @return the raw data map/list returned by the SDK, or an error map
     */
    private suspend fun fetchHistory(dataType: Int, label: String): Any? {
        return try {
            withTimeout(HISTORY_TIMEOUT_MS) {
                suspendCancellableCoroutine { cont ->
                    Log.d(TAG, "Fetching $label history (dataType=$dataType)…")
                    YCBTClient.healthHistoryData(dataType, object : BleDataResponse {
                        override fun onDataResponse(code: Int, ratio: Float, data: HashMap<*, *>?) {
                            Log.d(TAG, "$label response: code=$code, data keys=${data?.keys}")
                            if (cont.isActive) {
                                if (code == 0 && data != null) {
                                    cont.resume(sanitiseForJson(data))
                                } else {
                                    cont.resume(
                                        mapOf("error" to "code=$code", "label" to label)
                                    )
                                }
                            }
                        }
                    })
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching $label", e)
            mapOf("error" to (e.message ?: "timeout"), "label" to label)
        }
    }

    // ── Helpers ──────────────────────────────────────────────────

    /**
     * Recursively converts SDK HashMap / ArrayList structures into
     * standard Map / List types that Gson can serialise cleanly.
     */
    private fun sanitiseForJson(obj: Any?): Any? = when (obj) {
        null -> null
        is Map<*, *> -> obj.entries.associate { (k, v) ->
            k.toString() to sanitiseForJson(v)
        }
        is List<*> -> obj.map { sanitiseForJson(it) }
        is Array<*> -> obj.map { sanitiseForJson(it) }
        is ByteArray -> obj.map { it.toInt() and 0xFF }
        is Number, is Boolean, is String -> obj
        else -> obj.toString()
    }
}

package com.sleepalfa.sleepalfa.extraction.sleepring

import android.util.Log
import com.yucheng.ycbtsdk.YCBTClient
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume

/** Wraps the callback-based SDK history call in a single suspending fetch with timeout. */
internal class YcbtHistoryFetcher(private val logger: YcbtLogger) {

    companion object {
        private const val TAG = "YcbtHistoryFetcher"
        private const val HISTORY_TIMEOUT_MS = 30_000L
    }

    /** Returns the raw SDK payload on success, null on timeout/error/non-zero code. */
    suspend fun fetch(dataType: Int, label: String): HashMap<*, *>? = try {
        withTimeout(HISTORY_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                logger.log("  → calling YCBTClient.healthHistoryData(0x${dataType.toString(16)}) …")
                YCBTClient.healthHistoryData(dataType) { code, ratio, data ->
                    logger.log("  ← callback for $label: code=$code, ratio=$ratio, data=${describeData(data)}")
                    if (cont.isActive) {
                        cont.resume(if (code == 0) data else null)
                    }
                }
            }
        }
    } catch (e: Exception) {
        logger.log("  ✗ EXCEPTION fetching $label: ${e.javaClass.simpleName}: ${e.message}")
        Log.e(TAG, "Error fetching SDK data for $label", e)
        null
    }

    private fun describeData(data: HashMap<*, *>?): String {
        if (data == null) return "null"
        val sb = StringBuilder("{size=${data.size}")
        for ((k, v) in data.entries.take(6)) {
            val desc = when (v) {
                null           -> "null"
                is List<*>     -> "List[${v.size}]"
                is Map<*, *>   -> "Map[${v.size}]"
                is ByteArray   -> "byte[${v.size}]"
                else           -> v.toString().take(80)
            }
            sb.append(", $k=$desc")
        }
        if (data.size > 6) sb.append(", …${data.size - 6} more")
        sb.append("}")
        return sb.toString()
    }
}

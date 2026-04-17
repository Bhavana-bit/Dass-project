package com.sleepalfa.sleepalfa.extraction.sleepring

import android.content.Context
import com.sleepalfa.sleepalfa.extraction.DataExtractionResult
import com.sleepalfa.sleepalfa.extraction.DeviceDataExtractor
import com.sleepalfa.sleepalfa.extraction.ExtractionQuery
import com.sleepalfa.sleepalfa.extraction.HealthRecordTranslator
import com.sleepalfa.sleepalfa.extraction.models.HealthMetricType
import com.sleepalfa.sleepalfa.extraction.models.HealthRecord

/**
 * Extracts health history from a YCBT ring over BLE.
 *
 * Each concern lives in its own collaborator:
 *   - [YcbtSdkConnector]    SDK init + connection lifecycle
 *   - [YcbtHistoryFetcher]  callback → coroutine bridge
 *   - [SdkHistoryParser]    one strategy per SDK data type (see [SdkHistoryParsers])
 *   - [YcbtLogger]          timestamped log lines (Logcat + optional UI sink)
 *
 * Set [deviceMac] (and optionally [onLogMessage]) before calling
 * [extractAllHistory]. Public API is preserved for legacy call sites.
 */
class RingBleDataExtractor(@Suppress("UNUSED_PARAMETER") context: Context) : DeviceDataExtractor {

    companion object {
        private const val TAG = "RingBleDataExtractor"
    }

    override val extractorId = "ycbt_ring_ble"
    override val displayName = "YCBT Ring (BLE Direct)"
    override val supportedMetrics: Set<HealthMetricType> = setOf(
        HealthMetricType.HEART_RATE,
        HealthMetricType.BLOOD_PRESSURE,
        HealthMetricType.BLOOD_OXYGEN,
        HealthMetricType.SLEEP,
        HealthMetricType.SPORT,
        HealthMetricType.SPORT_MODE,
        HealthMetricType.TEMPERATURE,
        HealthMetricType.BREATHING_RATE,
        HealthMetricType.HRV,
        HealthMetricType.BLOOD_SUGAR,
        HealthMetricType.COMPOSITE,
        HealthMetricType.COMPREHENSIVE_MEASURE,
        HealthMetricType.BODY_DATA
    )

    // ── Collaborators ─────────────────────────────────────────────
    private val logger = YcbtLogger(TAG)
    private val connector = YcbtSdkConnector(logger)
    private val fetcher = YcbtHistoryFetcher(logger)

    // ── Public state (preserves existing external API) ────────────

    /** MAC address of the connected device — **must** be set before extraction. */
    var deviceMac: String
        get() = connector.deviceMac
        set(value) { connector.deviceMac = value }

    /** Model name of the connected device. */
    var deviceModel: String = "YCBT Ring"

    /** Callback invoked on the caller's thread for every log line. */
    var onLogMessage: ((String) -> Unit)?
        get() = logger.sink
        set(value) { logger.sink = value }

    // ── DeviceDataExtractor contract ──────────────────────────────

    override suspend fun authenticate(): DataExtractionResult<Boolean> {
        connector.init()
        return DataExtractionResult.Success(data = true)
    }

    override fun isAuthenticated(): Boolean = connector.isInitialised

    override suspend fun extractRecords(
        query: ExtractionQuery
    ): DataExtractionResult<List<HealthRecord>> {
        connector.init()
        if (!connector.connect()) return DataExtractionResult.Success(data = emptyList())

        val requested =
            if (query.metricTypes.isEmpty()) supportedMetrics else query.metricTypes
        val ctx = ParserContext(deviceMac, deviceModel)
        val all = mutableListOf<HealthRecord>()

        for (metric in requested) {
            if (metric !in supportedMetrics) continue
            val parser = SdkHistoryParsers.forMetric(metric) ?: continue
            runCatching {
                val sdkData = fetcher.fetch(parser.dataType, metric.name) ?: return@runCatching
                all.addAll(parser.parse(sdkData, ctx))
            }.onFailure {
                logger.log("  ✗ EXCEPTION extracting $metric: ${it.javaClass.simpleName}: ${it.message}")
            }
        }

        return DataExtractionResult.Success(
            data = all.sortedByDescending { it.collectionTime }
        )
    }

    // ── Legacy public API ────────────────────────────────────────────────

    /**
     * Connect, fetch every supported metric and return (exportJson, records).
     * On connection failure returns an error JSON and an empty list.
     */
    suspend fun extractAllHistory(): Pair<String, List<HealthRecord>> {
        val startMs = System.currentTimeMillis()
        logger.log("──── Starting full extraction ────")

        connector.init()
        logger.log("YCBTClient connection state: ${connector.describeConnectionState()}")

        if (!connector.connect()) {
            val msg = "Could not establish SDK connection to $deviceMac — aborting extraction"
            logger.log(msg)
            return errorJson(msg) to emptyList()
        }
        logger.log("SDK connected — state: ${connector.describeConnectionState()}")

        val ctx = ParserContext(deviceMac, deviceModel)
        val records = mutableListOf<HealthRecord>()
        val parsers = SdkHistoryParsers.ALL

        for ((i, parser) in parsers.withIndex()) {
            logger.log("[${i + 1}/${parsers.size}] Fetching ${parser.label} …")
            val t0 = System.currentTimeMillis()
            val sdkData = fetcher.fetch(parser.dataType, parser.label)
            val elapsed = System.currentTimeMillis() - t0

            if (sdkData == null) {
                logger.log("  ✗ ${parser.label}: returned null (${elapsed} ms)")
                continue
            }
            runCatching { parser.parse(sdkData, ctx) }
                .onSuccess {
                    records.addAll(it)
                    logger.log("  ✓ ${parser.label}: ${it.size} records parsed (${elapsed} ms)")
                }
                .onFailure {
                    logger.log("  ⚠ ${parser.label}: raw data OK but parse failed: ${it.message} (${elapsed} ms)")
                }
        }

        val totalMs = System.currentTimeMillis() - startMs
        logger.log("──── Extraction complete (${totalMs} ms total) ────")
        logger.log("Total records parsed: ${records.size}")
        logger.log("Serialising to JSON …")

        val json = HealthRecordTranslator.toExportJson(records, extractorId)
        logger.log("JSON size: ${json.length} chars / ~${json.toByteArray().size / 1024} KB")
        return json to records
    }

    /** Legacy shortcut for callers that only need the export JSON. */
    suspend fun extractAllHistoryAsJson(): String = extractAllHistory().first

    /** Tear down the SDK BLE link. */
    fun disconnectSdk() = connector.disconnect()

    private fun errorJson(msg: String): String =
        """{"error":"${msg.replace("\"", "\\\"")}"}"""
}

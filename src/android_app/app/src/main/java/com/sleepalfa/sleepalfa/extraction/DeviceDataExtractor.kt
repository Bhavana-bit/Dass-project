package com.sleepalfa.sleepalfa.extraction

import com.sleepalfa.sleepalfa.extraction.models.DeviceInfo
import com.sleepalfa.sleepalfa.extraction.models.DeviceModelInfo
import com.sleepalfa.sleepalfa.extraction.models.HealthMetricType
import com.sleepalfa.sleepalfa.extraction.models.HealthRecord
import com.sleepalfa.sleepalfa.extraction.models.UserInfo

/**
 * Contract that every device-specific data extractor must fulfil.
 *
 * Implementations translate between a device platform's API / BLE protocol
 * and the unified [HealthRecord] model so that upstream code never needs
 * to know which device it is talking to.
 *
 * **Platform-agnostic**: this interface uses only Kotlin stdlib types.
 * Android-specific concerns (Context, permissions, etc.) should be injected
 * into the concrete implementation, not into this interface.
 */
interface DeviceDataExtractor {

    // ── Identity ────────────────────────────────────────────────────

    /** Unique, stable key identifying this extractor (e.g. "yucheng_sleep_ring"). */
    val extractorId: String

    /** Human-readable label shown in UI (e.g. "Yucheng Sleep Ring"). */
    val displayName: String

    /** The set of [HealthMetricType]s this extractor can supply. */
    val supportedMetrics: Set<HealthMetricType>

    // ── Lifecycle ───────────────────────────────────────────────────

    /**
     * Perform any one-time authentication / token fetch required before
     * data can be extracted.  Implementations that need no auth may
     * return [DataExtractionResult.Success] immediately.
     */
    suspend fun authenticate(): DataExtractionResult<Boolean>

    /**
     * Return `true` when the extractor has valid credentials / tokens
     * that have not expired.
     */
    fun isAuthenticated(): Boolean

    // ── Health data ─────────────────────────────────────────────────

    /**
     * Retrieve health records matching [query].
     *
     * Implementations must respect [ExtractionQuery.metricTypes] when non-empty
     * and silently ignore metric types they do not support.
     *
     * Pagination is supported via [ExtractionQuery.cursor] and the returned
     * [DataExtractionResult.Success.cursor] / [DataExtractionResult.Success.hasMore].
     */
    suspend fun extractRecords(query: ExtractionQuery): DataExtractionResult<List<HealthRecord>>

    /**
     * Convenience: extract only records of a single metric type.
     */
    suspend fun extractByMetric(
        metric: HealthMetricType,
        cursor: String? = null,
        limit: Int = 1000
    ): DataExtractionResult<List<HealthRecord>> {
        return extractRecords(
            ExtractionQuery(
                metricTypes = setOf(metric),
                cursor = cursor,
                limit = limit
            )
        )
    }

    // ── Device / user metadata (optional) ───────────────────────────

    /**
     * List devices known to this platform.
     * Implementations that do not expose device metadata may return
     * [DataExtractionResult.Error] with a "not supported" message.
     */
    suspend fun listDevices(
        cursor: String? = null
    ): DataExtractionResult<List<DeviceInfo>> =
        DataExtractionResult.Error(message = "Device listing not supported by $displayName")

    /**
     * List device models known to this platform.
     */
    suspend fun listDeviceModels(): DataExtractionResult<List<DeviceModelInfo>> =
        DataExtractionResult.Error(message = "Device-model listing not supported by $displayName")

    /**
     * List users bound to devices on this platform.
     */
    suspend fun listUsers(
        page: Int = 1
    ): DataExtractionResult<List<UserInfo>> =
        DataExtractionResult.Error(message = "User listing not supported by $displayName")
}

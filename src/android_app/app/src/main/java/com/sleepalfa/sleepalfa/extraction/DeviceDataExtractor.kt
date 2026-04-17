package com.sleepalfa.sleepalfa.extraction

import com.sleepalfa.sleepalfa.extraction.models.HealthMetricType
import com.sleepalfa.sleepalfa.extraction.models.HealthRecord

/**
 * Device-agnostic contract for pulling health data. Implementations translate
 * their BLE/API payloads into [HealthRecord]s so upstream code never sees
 * device-specific types. Uses Kotlin stdlib only — inject Android dependencies
 * into the concrete implementation, not this interface.
 */
interface DeviceDataExtractor {

    // ── Identity ────────────────────────────────────────────────────

    /** Stable id for this extractor (e.g. "ycbt_ring_ble"). */
    val extractorId: String

    /** UI-facing label. */
    val displayName: String

    /** Metrics this extractor can supply. */
    val supportedMetrics: Set<HealthMetricType>

    // ── Lifecycle ───────────────────────────────────────────────────

    /** Run any one-time auth/handshake. May return Success immediately if not needed. */
    suspend fun authenticate(): DataExtractionResult<Boolean>

    /** True when credentials/tokens are present and unexpired. */
    fun isAuthenticated(): Boolean

    // ── Health data ─────────────────────────────────────────────────

    /**
     * Fetch records matching [query]. Honour `metricTypes` when non-empty,
     * silently skip unsupported ones, and paginate via [ExtractionQuery.cursor]
     * and the cursor/hasMore fields on [DataExtractionResult.Success].
     */
    suspend fun extractRecords(query: ExtractionQuery): DataExtractionResult<List<HealthRecord>>

}

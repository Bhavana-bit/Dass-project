package com.sleepalfa.sleepalfa.extraction

import com.sleepalfa.sleepalfa.extraction.models.HealthMetricType
import com.sleepalfa.sleepalfa.extraction.models.HealthRecord

/**
 * Sealed hierarchy representing the outcome of any data-extraction operation.
 *
 * Platform-agnostic: no Android dependencies.
 */
sealed class DataExtractionResult<out T> {

    /**
     * The operation succeeded and produced [data].
     * [hasMore] indicates whether further pages are available for pagination.
     * [cursor] carries the opaque pagination token (e.g. `latestId`) for the next call.
     */
    data class Success<T>(
        val data: T,
        val hasMore: Boolean = false,
        val cursor: String? = null
    ) : DataExtractionResult<T>()

    /**
     * The operation failed.
     * [code] is the device / server error code (nullable if unknown).
     * [message] is a human-readable description.
     * [cause] is the underlying exception, if any.
     */
    data class Error(
        val code: Int? = null,
        val message: String,
        val cause: Throwable? = null
    ) : DataExtractionResult<Nothing>()
}

/**
 * Convenience alias for a result carrying a list of health records.
 */
typealias RecordListResult = DataExtractionResult<List<HealthRecord>>

/**
 * Query filters that callers can pass when requesting records.
 */
data class ExtractionQuery(
    /** Only return records of these metric types (empty = all). */
    val metricTypes: Set<HealthMetricType> = emptySet(),
    /** Only return records for this user (null = all). */
    val userId: String? = null,
    /** Only return records for this device MAC (null = all). */
    val deviceMac: String? = null,
    /** Only return records for this device ID (null = all). */
    val deviceId: String? = null,
    /** Pagination cursor from a previous result's [DataExtractionResult.Success.cursor]. */
    val cursor: String? = null,
    /** Maximum number of records to return per call. */
    val limit: Int = 1000
)

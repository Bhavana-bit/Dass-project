package com.sleepalfa.sleepalfa.extraction

import com.sleepalfa.sleepalfa.extraction.models.HealthMetricType
import com.sleepalfa.sleepalfa.extraction.models.HealthRecord

/**
 * Central orchestrator that manages a registry of [DeviceDataExtractor]
 * implementations and delegates data-extraction requests to the appropriate one(s).
 *
 * Usage:
 * ```
 * val manager = DataExtractionManager()
 * manager.register(SleepRingDataExtractor(config))
 *
 * // Pull heart-rate data from every registered extractor
 * val results = manager.extractAll(
 *     ExtractionQuery(metricTypes = setOf(HealthMetricType.HEART_RATE))
 * )
 * ```
 *
 * Platform-agnostic: no Android dependencies.
 */
class DataExtractionManager {

    /** Registered extractors keyed by [DeviceDataExtractor.extractorId]. */
    private val extractors = mutableMapOf<String, DeviceDataExtractor>()

    // ── Registry ────────────────────────────────────────────────────

    /** Register a new extractor. Replaces any previous one with the same ID. */
    fun register(extractor: DeviceDataExtractor) {
        extractors[extractor.extractorId] = extractor
    }

    /** Unregister an extractor by its ID. Returns the removed instance, or null. */
    fun unregister(extractorId: String): DeviceDataExtractor? =
        extractors.remove(extractorId)

    /** Retrieve a registered extractor by ID, or null if not registered. */
    fun getExtractor(extractorId: String): DeviceDataExtractor? =
        extractors[extractorId]

    /** All currently registered extractors. */
    fun registeredExtractors(): List<DeviceDataExtractor> =
        extractors.values.toList()

    /** Aggregate of all metric types supported across every registered extractor. */
    fun allSupportedMetrics(): Set<HealthMetricType> =
        extractors.values.flatMap { it.supportedMetrics }.toSet()

    // ── Extraction ──────────────────────────────────────────────────

    /**
     * Authenticate all registered extractors.
     * Returns a map of extractor ID → result.
     */
    suspend fun authenticateAll(): Map<String, DataExtractionResult<Boolean>> =
        extractors.mapValues { (_, extractor) ->
            try {
                extractor.authenticate()
            } catch (e: Exception) {
                DataExtractionResult.Error(
                    message = "Authentication failed for ${extractor.displayName}: ${e.message}",
                    cause = e
                )
            }
        }

    /**
     * Run [query] against every registered extractor that supports at least
     * one of the requested metric types.
     *
     * Returns a map of extractor ID → result list.  If [ExtractionQuery.metricTypes]
     * is empty, every extractor is queried for all its supported metrics.
     */
    suspend fun extractAll(
        query: ExtractionQuery = ExtractionQuery()
    ): Map<String, DataExtractionResult<List<HealthRecord>>> {
        val targets = if (query.metricTypes.isEmpty()) {
            extractors.values
        } else {
            extractors.values.filter { extractor ->
                extractor.supportedMetrics.any { it in query.metricTypes }
            }
        }

        return targets.associate { extractor ->
            extractor.extractorId to try {
                extractor.extractRecords(query)
            } catch (e: Exception) {
                DataExtractionResult.Error(
                    message = "Extraction failed for ${extractor.displayName}: ${e.message}",
                    cause = e
                )
            }
        }
    }

    /**
     * Extract records from a single extractor identified by [extractorId].
     */
    suspend fun extractFrom(
        extractorId: String,
        query: ExtractionQuery = ExtractionQuery()
    ): DataExtractionResult<List<HealthRecord>> {
        val extractor = extractors[extractorId]
            ?: return DataExtractionResult.Error(
                message = "No extractor registered with ID '$extractorId'"
            )
        return try {
            extractor.extractRecords(query)
        } catch (e: Exception) {
            DataExtractionResult.Error(
                message = "Extraction failed for ${extractor.displayName}: ${e.message}",
                cause = e
            )
        }
    }

    /**
     * Convenience: pull all records of a single [metric] from every extractor
     * that supports it, merging the results into one list sorted by
     * [HealthRecord.collectionTime] descending.
     */
    suspend fun extractMetric(
        metric: HealthMetricType,
        cursor: String? = null
    ): DataExtractionResult<List<HealthRecord>> {
        val query = ExtractionQuery(metricTypes = setOf(metric), cursor = cursor)
        val resultMap = extractAll(query)

        val allRecords = mutableListOf<HealthRecord>()
        val errors = mutableListOf<String>()

        for ((id, result) in resultMap) {
            when (result) {
                is DataExtractionResult.Success -> allRecords.addAll(result.data)
                is DataExtractionResult.Error -> errors.add("$id: ${result.message}")
            }
        }

        return if (allRecords.isNotEmpty() || errors.isEmpty()) {
            DataExtractionResult.Success(
                data = allRecords.sortedByDescending { it.collectionTime }
            )
        } else {
            DataExtractionResult.Error(
                message = "All extractors failed: ${errors.joinToString("; ")}"
            )
        }
    }
}

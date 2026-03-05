package com.sleepalfa.sleepalfa.extraction.sleepring

import com.sleepalfa.sleepalfa.extraction.DataExtractionResult
import com.sleepalfa.sleepalfa.extraction.DeviceDataExtractor
import com.sleepalfa.sleepalfa.extraction.ExtractionQuery
import com.sleepalfa.sleepalfa.extraction.models.*
import org.json.JSONObject

/**
 * [DeviceDataExtractor] implementation for the **Yucheng Sleep Ring**
 * cloud API (Open API Interface Documentation v1.9).
 *
 * Data is retrieved from the Yucheng servers via REST calls —
 * the ring itself syncs data to the cloud through its companion app / SDK.
 *
 * ### Quick start
 * ```
 * val config = SleepRingConfig(accessKey = "…", accessSecret = "…")
 * val extractor = SleepRingDataExtractor(config)
 * extractor.authenticate()
 *
 * val result = extractor.extractByMetric(HealthMetricType.SLEEP)
 * when (result) {
 *     is DataExtractionResult.Success -> result.data.forEach { println(it) }
 *     is DataExtractionResult.Error   -> println(result.message)
 * }
 * ```
 */
class SleepRingDataExtractor(
    config: SleepRingConfig
) : DeviceDataExtractor {

    private val apiClient = SleepRingApiClient(config)

    // ── Identity ────────────────────────────────────────────────

    override val extractorId: String = EXTRACTOR_ID
    override val displayName: String = "Yucheng Sleep Ring"

    override val supportedMetrics: Set<HealthMetricType> = setOf(
        HealthMetricType.HEART_RATE,
        HealthMetricType.BLOOD_OXYGEN,
        HealthMetricType.BLOOD_PRESSURE,
        HealthMetricType.BLOOD_SUGAR,
        HealthMetricType.HRV,
        HealthMetricType.SLEEP,
        HealthMetricType.SPORT,
        HealthMetricType.TEMPERATURE,
        HealthMetricType.BREATHING_RATE,
        HealthMetricType.ECG,
        HealthMetricType.ECG_VOLTAGE,
    )

    // ── Lifecycle ───────────────────────────────────────────────

    override suspend fun authenticate(): DataExtractionResult<Boolean> {
        return when (val result = apiClient.ensureToken()) {
            is DataExtractionResult.Success -> DataExtractionResult.Success(true)
            is DataExtractionResult.Error -> DataExtractionResult.Error(
                code = result.code,
                message = result.message,
                cause = result.cause
            )
        }
    }

    override fun isAuthenticated(): Boolean = apiClient.hasValidToken()

    // ── Health data ─────────────────────────────────────────────

    override suspend fun extractRecords(
        query: ExtractionQuery
    ): DataExtractionResult<List<HealthRecord>> {
        // Determine which metrics to fetch
        val metrics = query.metricTypes.ifEmpty { supportedMetrics }

        val allRecords = mutableListOf<HealthRecord>()
        val errors = mutableListOf<String>()

        for (metric in metrics) {
            if (metric !in supportedMetrics) continue

            when (val result = fetchMetric(metric, query)) {
                is DataExtractionResult.Success -> allRecords.addAll(result.data)
                is DataExtractionResult.Error -> errors.add("${metric.name}: ${result.message}")
            }
        }

        if (allRecords.isEmpty() && errors.isNotEmpty()) {
            return DataExtractionResult.Error(
                message = "All requested metrics failed: ${errors.joinToString("; ")}"
            )
        }

        return DataExtractionResult.Success(
            data = allRecords.sortedByDescending { it.collectionTime },
            hasMore = allRecords.size >= query.limit
        )
    }

    // ── Device / user metadata ──────────────────────────────────

    override suspend fun listDevices(
        cursor: String?
    ): DataExtractionResult<List<DeviceInfo>> {
        return when (val result = apiClient.fetchDeviceList(latestId = cursor)) {
            is DataExtractionResult.Success -> {
                val arr = result.data.records
                val devices = (0 until arr.length()).map { i ->
                    SleepRingRecordMapper.parseDeviceInfo(arr.getJSONObject(i))
                }
                DataExtractionResult.Success(
                    data = devices,
                    hasMore = result.data.count >= MAX_PAGE_SIZE,
                    cursor = devices.lastOrNull()?.deviceId
                )
            }
            is DataExtractionResult.Error -> result
        }
    }

    override suspend fun listDeviceModels(): DataExtractionResult<List<DeviceModelInfo>> {
        return when (val result = apiClient.fetchDeviceModelList()) {
            is DataExtractionResult.Success -> {
                val arr = result.data
                val models = (0 until arr.length()).map { i ->
                    SleepRingRecordMapper.parseDeviceModelInfo(arr.getJSONObject(i))
                }
                DataExtractionResult.Success(models)
            }
            is DataExtractionResult.Error -> result
        }
    }

    override suspend fun listUsers(page: Int): DataExtractionResult<List<UserInfo>> {
        return when (val result = apiClient.fetchUserList(page = page)) {
            is DataExtractionResult.Success -> {
                val arr = result.data.records
                val users = (0 until arr.length()).map { i ->
                    SleepRingRecordMapper.parseUserInfo(arr.getJSONObject(i))
                }
                DataExtractionResult.Success(
                    data = users,
                    hasMore = result.data.count >= MAX_PAGE_SIZE
                )
            }
            is DataExtractionResult.Error -> result
        }
    }

    // ── Internal: per-metric fetch dispatch ─────────────────────

    private suspend fun fetchMetric(
        metric: HealthMetricType,
        query: ExtractionQuery
    ): DataExtractionResult<List<HealthRecord>> {
        val resource = metricToResource(metric)

        return when (val pagedResult = fetchPage(resource, query)) {
            is DataExtractionResult.Success -> {
                val arr = pagedResult.data.records
                val records: List<HealthRecord> = (0 until arr.length()).map { i ->
                    mapRecord(metric, arr.getJSONObject(i))
                }
                DataExtractionResult.Success(
                    data = records,
                    hasMore = pagedResult.data.count >= MAX_PAGE_SIZE,
                    cursor = lastId(metric, records)
                )
            }
            is DataExtractionResult.Error -> pagedResult
        }
    }

    /**
     * Chooses the right API call depending on query scope (batch / user / device).
     */
    private suspend fun fetchPage(
        resource: String,
        query: ExtractionQuery
    ): DataExtractionResult<SleepRingApiClient.PagedResponse> {
        return when {
            query.userId != null -> apiClient.fetchHealthMetricByUser(
                resource = resource,
                userId = query.userId,
                latestId = query.cursor
            )
            query.deviceId != null || query.deviceMac != null -> apiClient.fetchHealthMetricByDevice(
                resource = resource,
                deviceId = query.deviceId,
                deviceMac = query.deviceMac,
                latestId = query.cursor
            )
            else -> apiClient.fetchHealthMetricBatch(
                resource = resource,
                latestId = query.cursor
            )
        }
    }

    // ── Mapping helpers ─────────────────────────────────────────

    private fun mapRecord(metric: HealthMetricType, json: JSONObject): HealthRecord =
        when (metric) {
            HealthMetricType.HEART_RATE     -> SleepRingRecordMapper.parseHeartRate(json)
            HealthMetricType.BLOOD_OXYGEN   -> SleepRingRecordMapper.parseBloodOxygen(json)
            HealthMetricType.BLOOD_PRESSURE -> SleepRingRecordMapper.parseBloodPressure(json)
            HealthMetricType.BLOOD_SUGAR    -> SleepRingRecordMapper.parseBloodSugar(json)
            HealthMetricType.HRV            -> SleepRingRecordMapper.parseHrv(json)
            HealthMetricType.SLEEP          -> SleepRingRecordMapper.parseSleep(json)
            HealthMetricType.SPORT          -> SleepRingRecordMapper.parseSport(json)
            HealthMetricType.TEMPERATURE    -> SleepRingRecordMapper.parseTemperature(json)
            HealthMetricType.BREATHING_RATE -> SleepRingRecordMapper.parseBreathingRate(json)
            HealthMetricType.ECG            -> SleepRingRecordMapper.parseEcg(json)
            HealthMetricType.ECG_VOLTAGE    -> SleepRingRecordMapper.parseEcgVoltage(json)
            else -> throw IllegalArgumentException("Cloud API does not support metric: $metric")
        }

    /**
     * Map [HealthMetricType] to the Yucheng API resource path segment.
     */
    private fun metricToResource(metric: HealthMetricType): String = when (metric) {
        HealthMetricType.HEART_RATE     -> "heart_rate"
        HealthMetricType.BLOOD_OXYGEN   -> "blood_oxygen"
        HealthMetricType.BLOOD_PRESSURE -> "blood_pressure"
        HealthMetricType.BLOOD_SUGAR    -> "blood_sugar"
        HealthMetricType.HRV            -> "hrv"
        HealthMetricType.SLEEP          -> "sleep"
        HealthMetricType.SPORT          -> "sport"
        HealthMetricType.TEMPERATURE    -> "temperature"
        HealthMetricType.BREATHING_RATE -> "breathing_rate"
        HealthMetricType.ECG            -> "ecg"
        HealthMetricType.ECG_VOLTAGE    -> "ecg/mv"
        else -> throw IllegalArgumentException("Cloud API does not support metric: $metric")
    }

    /**
     * Extract the server-assigned ID from the last record for cursor pagination.
     */
    private fun lastId(metric: HealthMetricType, records: List<HealthRecord>): String? {
        return records.lastOrNull()?.recordId?.ifBlank { null }
    }

    companion object {
        const val EXTRACTOR_ID = "yucheng_sleep_ring"
        private const val MAX_PAGE_SIZE = 1000
    }
}

package com.sleepalfa.sleepalfa.extraction.sleepring

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.sleepalfa.sleepalfa.extraction.DataExtractionResult
import com.sleepalfa.sleepalfa.extraction.DeviceDataExtractor
import com.sleepalfa.sleepalfa.extraction.ExtractionQuery
import com.sleepalfa.sleepalfa.extraction.models.*
import com.yucheng.ycbtsdk.Constants
import com.yucheng.ycbtsdk.YCBTClient
import com.yucheng.ycbtsdk.response.BleConnectResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

/**
 * Extracts health history data from a connected YCBT ring over Bluetooth.
 *
 * The SDK requires its own BLE connection (separate from any raw GATT connection
 * managed by [BleGattManager]).  Before fetching history data this class calls
 * [YCBTClient.reconnectDevice] to establish the SDK-level connection and waits
 * for [Constants.BLEState.ReadWriteOK].
 *
 * Set [onLogMessage] before calling extraction methods to receive timestamped
 * progress messages suitable for on-screen debugging.
 */
class RingBleDataExtractor(private val context: Context) : DeviceDataExtractor {

    companion object {
        private const val TAG = "RingBleDataExtractor"
        private const val HISTORY_TIMEOUT_MS = 30_000L
        private const val SDK_CONNECT_TIMEOUT_MS = 30_000L
        private val TS_FMT = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
        private val ISO_FMT = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US)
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

    val gson: Gson = GsonBuilder().setPrettyPrinting().create()

    /** Callback invoked on the **calling coroutine's thread** with each log line. */
    var onLogMessage: ((String) -> Unit)? = null

    /** MAC address of the connected device — **must** be set before extraction. */
    var deviceMac: String = "unknown"

    /** Model name of the connected device. */
    var deviceModel: String = "YCBT Ring"

    private var sdkInitialised = false

    /**
     * Deferred used by [connectToDevice] to wait for ReadWriteOK (or failure)
     * from the SDK state-change callback.
     */
    @Volatile
    private var connectionWaiter: CompletableDeferred<Boolean>? = null

    /** Receives SDK-level BLE state transitions (Connecting, ReadWriteOK, …). */
    private val sdkStateCallback = BleConnectResponse { state ->
        log("SDK BLE state → ${describeSdkState(state)}")
        when (state) {
            Constants.BLEState.ReadWriteOK -> connectionWaiter?.complete(true)
            Constants.BLEState.Disconnect  -> connectionWaiter?.complete(false)
        }
    }

    private fun log(msg: String) {
        val ts = TS_FMT.format(Date())
        val line = "[$ts] $msg"
        Log.d(TAG, line)
        onLogMessage?.invoke(line)
    }

    // ── DeviceDataExtractor interface ───────────────────────────

    override suspend fun authenticate(): DataExtractionResult<Boolean> {
        initSdk()
        return DataExtractionResult.Success(data = true)
    }

    override fun isAuthenticated(): Boolean = sdkInitialised

    override suspend fun extractRecords(query: ExtractionQuery): DataExtractionResult<List<HealthRecord>> {
        initSdk()
        if (!connectToDevice()) {
            return DataExtractionResult.Success(data = emptyList())
        }

        val requestedMetrics = if (query.metricTypes.isEmpty()) supportedMetrics else query.metricTypes
        val allRecords = mutableListOf<HealthRecord>()

        for (metric in requestedMetrics) {
            if (metric !in supportedMetrics) continue
            try {
                val records = fetchRecordsForMetric(metric)
                allRecords.addAll(records)
            } catch (e: Exception) {
                log("  ✗ EXCEPTION extracting $metric: ${e.javaClass.simpleName}: ${e.message}")
            }
        }

        return DataExtractionResult.Success(
            data = allRecords.sortedByDescending { it.collectionTime }
        )
    }

    // ── SDK initialisation ──────────────────────────────────────

    fun initSdk() {
        if (sdkInitialised) return
        log("initSdk() — registering BLE state callback …")
        try {
            // initClient is called in SleepAlfaApp.onCreate() (Application level)
            // as required by the SDK docs.  Here we only register our callback.
            YCBTClient.registerBleStateChange(sdkStateCallback)
            sdkInitialised = true
            log("initSdk() — SDK callback registered OK")
        } catch (e: Exception) {
            log("initSdk() — EXCEPTION: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    // ── SDK connection ──────────────────────────────────────────

    /**
     * Connects to the ring through the YCBT SDK layer using
     * [YCBTClient.reconnectDevice] (scan-based, same approach as demo app).
     *
     * @return `true` once [Constants.BLEState.ReadWriteOK] is reached.
     */
    suspend fun connectToDevice(): Boolean {
        if (deviceMac == "unknown" || deviceMac.isBlank()) {
            log("connectToDevice() — no MAC address set, cannot connect")
            return false
        }

        // Already connected through the SDK?
        val currentState = YCBTClient.connectState()
        if (currentState == Constants.BLEState.ReadWriteOK) {
            log("connectToDevice() — SDK already connected (ReadWriteOK)")
            return true
        }

        log("connectToDevice() — reconnecting via SDK to $deviceMac …")
        val waiter = CompletableDeferred<Boolean>()
        connectionWaiter = waiter

        val connected = try {
            YCBTClient.reconnectDevice(deviceMac) { code ->
                log("connectToDevice() — reconnectDevice callback code=$code")
            }

            withTimeout(SDK_CONNECT_TIMEOUT_MS) { waiter.await() }
        } catch (e: Exception) {
            log("connectToDevice() — EXCEPTION: ${e.javaClass.simpleName}: ${e.message}")
            false
        } finally {
            connectionWaiter = null
        }

        if (connected) {
            // Allow the SDK / ring firmware time to fully settle after ReadWriteOK
            // before sending data commands. The demo app has inherent human delay
            // (navigating UI, clicking buttons); we add a short programmatic one.
            log("connectToDevice() — ReadWriteOK, settling 1.5 s …")
            kotlinx.coroutines.delay(1500)
        }

        return connected
    }

    /** Disconnect the SDK-level BLE link (does not affect BleGattManager). */
    fun disconnectSdk() {
        try { YCBTClient.disconnectBle() } catch (_: Exception) { }
    }

    // ── Full extraction (JSON export for logs screen) ───────────

    /**
     * Extracts all health history and returns a JSON string plus structured records.
     *
     * Automatically initialises the SDK and connects to the ring (via MAC) before
     * querying data.  The caller must set [deviceMac] beforehand.
     */
    suspend fun extractAllHistory(): Pair<String, List<HealthRecord>> {
        val payload = mutableMapOf<String, Any?>()
        val allRecords = mutableListOf<HealthRecord>()
        val startMs = System.currentTimeMillis()

        log("──── Starting full extraction ────")

        // ── Step 1: Initialise SDK ──────────────────────────────
        initSdk()
        log("YCBTClient connection state: ${describeConnectionState()}")

        // ── Step 2: Connect to ring through SDK ─────────────────
        if (!connectToDevice()) {
            val msg = "Could not establish SDK connection to $deviceMac — aborting extraction"
            log(msg)
            payload["error"] = msg
            return Pair(gson.toJson(payload), emptyList())
        }
        log("SDK connected — state: ${describeConnectionState()}")

        // ── Step 3: Fetch history data ─────────────────────────
        payload["extraction_timestamp"] = ISO_FMT.format(Date())

        data class HistorySpec(
            val key: String,
            val dataType: Int,
            val desc: String,
            val parser: (HashMap<*, *>) -> List<HealthRecord>
        )

        val specs = listOf(
            HistorySpec("sport", Constants.DATATYPE.Health_HistorySport, "Sport (steps/cal/dist)") { parseSportHistory(it) },
            HistorySpec("sleep", Constants.DATATYPE.Health_HistorySleep, "Sleep") { parseSleepHistory(it) },
            HistorySpec("heart_rate", Constants.DATATYPE.Health_HistoryHeart, "Heart Rate") { parseHeartRateHistory(it) },
            HistorySpec("blood_pressure", Constants.DATATYPE.Health_HistoryBlood, "Blood Pressure") { parseBloodPressureHistory(it) },
            HistorySpec("composite", Constants.DATATYPE.Health_HistoryAll, "Composite (SpO2/temp/HRV/…)") { parseCompositeHistory(it) },
            HistorySpec("comprehensive", Constants.DATATYPE.Health_HistoryComprehensiveMeasureData, "Comprehensive (lipids/UA/ketones)") { parseComprehensiveHistory(it) },
            HistorySpec("body_data", Constants.DATATYPE.Health_History_Body_Data, "Body / Pressure / VO2max") { parseBodyDataHistory(it) }
        )

        for ((index, spec) in specs.withIndex()) {
            log("[${index + 1}/${specs.size}] Fetching ${spec.desc} …")
            val t0 = System.currentTimeMillis()

            val sdkResult = fetchHistorySdkData(spec.dataType, spec.key)
            val elapsed = System.currentTimeMillis() - t0

            if (sdkResult == null) {
                payload[spec.key] = mapOf("error" to "null_or_failed", "label" to spec.key)
                log("  ✗ ${spec.key}: returned null (${elapsed} ms)")
            } else {
                // Produce JSON-safe version for export
                payload[spec.key] = sanitiseForJson(sdkResult)

                // Parse into structured HealthRecord objects
                try {
                    val records = spec.parser(sdkResult)
                    allRecords.addAll(records)
                    log("  ✓ ${spec.key}: ${records.size} records parsed (${elapsed} ms)")
                } catch (e: Exception) {
                    log("  ⚠ ${spec.key}: raw data OK but parse failed: ${e.message} (${elapsed} ms)")
                }
            }
        }

        val totalMs = System.currentTimeMillis() - startMs
        log("──── Extraction complete (${totalMs} ms total) ────")
        log("Total records parsed: ${allRecords.size}")
        log("Serialising to JSON …")

        val json = gson.toJson(payload)
        log("JSON size: ${json.length} chars / ~${json.toByteArray().size / 1024} KB")
        return Pair(json, allRecords)
    }

    /**
     * Legacy method for backward compatibility with existing UI code.
     * Returns JSON string only.
     */
    suspend fun extractAllHistoryAsJson(): String {
        return extractAllHistory().first
    }

    // ── Per-metric fetch for DeviceDataExtractor interface ──────

    private suspend fun fetchRecordsForMetric(metric: HealthMetricType): List<HealthRecord> {
        data class MetricSpec(val dataType: Int, val parser: (HashMap<*, *>) -> List<HealthRecord>)

        val spec = when (metric) {
            HealthMetricType.SPORT -> MetricSpec(Constants.DATATYPE.Health_HistorySport) { parseSportHistory(it) }
            HealthMetricType.SLEEP -> MetricSpec(Constants.DATATYPE.Health_HistorySleep) { parseSleepHistory(it) }
            HealthMetricType.HEART_RATE -> MetricSpec(Constants.DATATYPE.Health_HistoryHeart) { parseHeartRateHistory(it) }
            HealthMetricType.BLOOD_PRESSURE -> MetricSpec(Constants.DATATYPE.Health_HistoryBlood) { parseBloodPressureHistory(it) }
            HealthMetricType.BLOOD_OXYGEN, HealthMetricType.TEMPERATURE,
            HealthMetricType.BREATHING_RATE, HealthMetricType.HRV,
            HealthMetricType.BLOOD_SUGAR, HealthMetricType.COMPOSITE ->
                MetricSpec(Constants.DATATYPE.Health_HistoryAll) { parseCompositeHistory(it) }
            HealthMetricType.COMPREHENSIVE_MEASURE ->
                MetricSpec(Constants.DATATYPE.Health_HistoryComprehensiveMeasureData) { parseComprehensiveHistory(it) }
            HealthMetricType.SPORT_MODE -> MetricSpec(Constants.DATATYPE.Health_HistorySportMode) { parseSportModeHistory(it) }
            HealthMetricType.BODY_DATA -> MetricSpec(Constants.DATATYPE.Health_History_Body_Data) { parseBodyDataHistory(it) }
            else -> return emptyList()
        }

        val sdkData = fetchHistorySdkData(spec.dataType, metric.name) ?: return emptyList()
        return spec.parser(sdkData)
    }

    // ── SDK HashMap fetch ─────────────────────────────────────

    private suspend fun fetchHistorySdkData(dataType: Int, label: String): HashMap<*, *>? {
        return try {
            withTimeout(HISTORY_TIMEOUT_MS) {
                suspendCancellableCoroutine { cont ->
                    log("  → calling YCBTClient.healthHistoryData(0x${dataType.toString(16)}) …")
                    YCBTClient.healthHistoryData(dataType) { code, ratio, data ->
                        log("  ← callback for $label: code=$code, ratio=$ratio, data=${describeData(data)}")
                        if (cont.isActive) {
                            if (code == 0 && data != null) {
                                cont.resume(data)
                            } else {
                                cont.resume(null)
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            log("  ✗ EXCEPTION fetching $label: ${e.javaClass.simpleName}: ${e.message}")
            Log.e(TAG, "Error fetching SDK data for $label", e)
            null
        }
    }

    // ── Parsers: SDK HashMap → HealthRecord ─────────────────────

    private fun parseSportHistory(sdkData: HashMap<*, *>): List<HealthRecord> {
        val dataList = sdkData["data"] as? List<*> ?: return emptyList()
        return dataList.mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            val startTime = toLong(map["sportStartTime"]) ?: return@mapNotNull null
            val endTime = toLong(map["sportEndTime"]) ?: 0L
            SportRecord(
                recordId = generateId(),
                collectionTime = formatTimestamp(startTime),
                userId = "",
                deviceMac = deviceMac,
                deviceModel = deviceModel,
                sportType = 0,
                steps = toInt(map["sportStep"]) ?: 0,
                distance = toInt(map["sportDistance"]) ?: 0,
                calories = (toInt(map["sportCalorie"]) ?: 0).toDouble(),
                startTime = formatTimestamp(startTime),
                endTime = formatTimestamp(endTime),
                exerciseDurationSeconds = if (endTime > startTime) ((endTime - startTime) / 1000).toInt() else 0
            )
        }
    }

    private fun parseSleepHistory(sdkData: HashMap<*, *>): List<HealthRecord> {
        val dataObj = sdkData["data"] ?: return emptyList()
        val sleepEntries = when (dataObj) {
            is List<*> -> dataObj.filterIsInstance<Map<*, *>>()
            is Map<*, *> -> listOf(dataObj)
            else -> return emptyList()
        }

        return sleepEntries.mapNotNull { map ->
            val startTime = toLong(map["startTime"]) ?: return@mapNotNull null
            val endTime = toLong(map["endTime"]) ?: 0L
            val deepSleepSec = toInt(map["deepSleepTotal"]) ?: 0
            val lightSleepSec = toInt(map["lightSleepTotal"]) ?: 0
            val remSec = toInt(map["rapidEyeMovementTotal"]) ?: 0
            val wakeDuration = toInt(map["wakeDuration"]) ?: 0
            val wakeCount = toInt(map["wakeCount"]) ?: 0
            val deepSleepCount = toInt(map["deepSleepCount"]) ?: 0

            // Parse detailed sleep phases
            val sleepDataList = map["sleepData"] as? List<*> ?: emptyList<Any>()
            val phases = sleepDataList.mapNotNull { phaseItem ->
                val phaseMap = phaseItem as? Map<*, *> ?: return@mapNotNull null
                val sleepType = toInt(phaseMap["sleepType"]) ?: return@mapNotNull null
                val phaseStart = toLong(phaseMap["sleepStartTime"]) ?: return@mapNotNull null
                val durationSec = toInt(phaseMap["sleepLen"]) ?: 0
                // Map SDK sleep types: 0xF1=Deep, 0xF2=Light, 0xF3=REM, 0xF4=Awake, 0xF5=Nap
                val mappedType = when (sleepType) {
                    0xF1 -> 2  // Deep
                    0xF2 -> 1  // Light
                    0xF3 -> 3  // REM
                    0xF4 -> 4  // Awake
                    0xF5 -> 1  // Nap → mapped to Light
                    else -> sleepType
                }
                SleepPhase(
                    startTimestamp = formatTimestamp(phaseStart),
                    sleepType = mappedType,
                    durationSeconds = durationSec
                )
            }

            val totalSleepMin = (deepSleepSec + lightSleepSec + remSec) / 60

            SleepRecord(
                recordId = generateId(),
                collectionTime = formatTimestamp(startTime),
                userId = "",
                deviceMac = deviceMac,
                deviceModel = deviceModel,
                startTime = formatTimestamp(startTime),
                endTime = formatTimestamp(endTime),
                sleepDurationMinutes = totalSleepMin,
                deepSleepMinutes = deepSleepSec / 60,
                deepSleepCount = if (deepSleepCount == 65535) 0 else deepSleepCount,
                lightSleepMinutes = lightSleepSec / 60,
                lightSleepCount = 0,
                wakeMinutes = wakeDuration / 60,
                wakeCount = wakeCount,
                remMinutes = remSec / 60,
                phases = phases
            )
        }
    }

    private fun parseHeartRateHistory(sdkData: HashMap<*, *>): List<HealthRecord> {
        val dataList = sdkData["data"] as? List<*> ?: return emptyList()
        return dataList.mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            val timestamp = toLong(map["heartStartTime"]) ?: return@mapNotNull null
            val value = toInt(map["heartValue"]) ?: return@mapNotNull null
            if (value <= 0) return@mapNotNull null
            HeartRateRecord(
                recordId = generateId(),
                collectionTime = formatTimestamp(timestamp),
                userId = "",
                deviceMac = deviceMac,
                deviceModel = deviceModel,
                heartRate = value
            )
        }
    }

    private fun parseBloodPressureHistory(sdkData: HashMap<*, *>): List<HealthRecord> {
        val dataObj = sdkData["data"] ?: return emptyList()
        val entries = when (dataObj) {
            is List<*> -> dataObj.filterIsInstance<Map<*, *>>()
            is Map<*, *> -> listOf(dataObj)
            else -> return emptyList()
        }

        return entries.mapNotNull { map ->
            val timestamp = toLong(map["bloodStartTime"]) ?: return@mapNotNull null
            val sbp = toInt(map["bloodSBP"]) ?: return@mapNotNull null
            val dbp = toInt(map["bloodDBP"]) ?: return@mapNotNull null
            if (sbp <= 0 && dbp <= 0) return@mapNotNull null
            BloodPressureRecord(
                recordId = generateId(),
                collectionTime = formatTimestamp(timestamp),
                userId = "",
                deviceMac = deviceMac,
                deviceModel = deviceModel,
                systolic = sbp,
                diastolic = dbp
            )
        }
    }

    private fun parseCompositeHistory(sdkData: HashMap<*, *>): List<HealthRecord> {
        val dataObj = sdkData["data"] ?: return emptyList()
        val entries = when (dataObj) {
            is List<*> -> dataObj.filterIsInstance<Map<*, *>>()
            is Map<*, *> -> listOf(dataObj)
            else -> return emptyList()
        }

        val records = mutableListOf<HealthRecord>()
        for (map in entries) {
            val timestamp = toLong(map["startTime"]) ?: continue
            val time = formatTimestamp(timestamp)

            val heartRate = toInt(map["heartValue"]) ?: 0
            val spo2 = toInt(map["OOValue"]) ?: 0
            val respRate = toInt(map["respiratoryRateValue"]) ?: 0
            val hrvVal = toInt(map["hrvValue"]) ?: 0
            val tempInt = toInt(map["tempIntValue"]) ?: 0
            val tempFloat = toInt(map["tempFloatValue"]) ?: 0
            val steps = toInt(map["stepValue"]) ?: 0
            val sbp = toInt(map["SBPValue"]) ?: 0
            val dbp = toInt(map["DBPValue"]) ?: 0
            val cvrr = toInt(map["cvrrValue"]) ?: 0
            val bodyFatInt = toInt(map["bodyFatIntValue"]) ?: 0
            val bodyFatFloat = toInt(map["bodyFatFloatValue"]) ?: 0
            val bloodSugar = toInt(map["bloodSugarValue"]) ?: 0

            val temperature = combineIntFloat(tempInt, tempFloat)
            val bodyFat = combineIntFloat(bodyFatInt, bodyFatFloat)

            // Create individual typed records from composite data (skip zero values)
            if (heartRate > 0) {
                records.add(
                    HeartRateRecord(
                        recordId = generateId(), collectionTime = time, userId = "",
                        deviceMac = deviceMac, deviceModel = deviceModel, heartRate = heartRate
                    )
                )
            }
            if (spo2 > 0) {
                records.add(
                    BloodOxygenRecord(
                        recordId = generateId(), collectionTime = time, userId = "",
                        deviceMac = deviceMac, deviceModel = deviceModel, spo2 = spo2
                    )
                )
            }
            if (respRate > 0) {
                records.add(
                    BreathingRateRecord(
                        recordId = generateId(), collectionTime = time, userId = "",
                        deviceMac = deviceMac, deviceModel = deviceModel, breathingRate = respRate
                    )
                )
            }
            if (hrvVal > 0) {
                records.add(
                    HrvRecord(
                        recordId = generateId(), collectionTime = time, userId = "",
                        deviceMac = deviceMac, deviceModel = deviceModel, hrv = hrvVal
                    )
                )
            }
            if (temperature > 0.0) {
                records.add(
                    TemperatureRecord(
                        recordId = generateId(), collectionTime = time, userId = "",
                        deviceMac = deviceMac, deviceModel = deviceModel, temperature = temperature
                    )
                )
            }
            if (sbp > 0 && dbp > 0) {
                records.add(
                    BloodPressureRecord(
                        recordId = generateId(), collectionTime = time, userId = "",
                        deviceMac = deviceMac, deviceModel = deviceModel, systolic = sbp, diastolic = dbp
                    )
                )
            }
            if (bloodSugar > 0) {
                records.add(
                    BloodSugarRecord(
                        recordId = generateId(), collectionTime = time, userId = "",
                        deviceMac = deviceMac, deviceModel = deviceModel, bloodSugar = bloodSugar.toDouble()
                    )
                )
            }

            // Also store the full composite record
            records.add(
                CompositeRecord(
                    recordId = generateId(), collectionTime = time, userId = "",
                    deviceMac = deviceMac, deviceModel = deviceModel,
                    steps = steps, heartRate = heartRate, diastolic = dbp, systolic = sbp,
                    spo2 = spo2, respiratoryRate = respRate, hrv = hrvVal, cvrr = cvrr,
                    temperature = temperature, bodyFat = bodyFat, bloodSugar = bloodSugar
                )
            )
        }
        return records
    }

    private fun parseComprehensiveHistory(sdkData: HashMap<*, *>): List<HealthRecord> {
        val dataObj = sdkData["data"] ?: return emptyList()
        val entries = when (dataObj) {
            is List<*> -> dataObj.filterIsInstance<Map<*, *>>()
            is Map<*, *> -> listOf(dataObj)
            else -> return emptyList()
        }

        return entries.mapNotNull { map ->
            val timestamp = toLong(map["time"]) ?: return@mapNotNull null
            ComprehensiveMeasureRecord(
                recordId = generateId(),
                collectionTime = formatTimestamp(timestamp),
                userId = "",
                deviceMac = deviceMac,
                deviceModel = deviceModel,
                bloodSugarModel = toInt(map["bloodSugarModel"]) ?: 0,
                bloodSugar = combineIntFloat(
                    toInt(map["bloodSugarInteger"]) ?: 0,
                    toInt(map["bloodSugarFloat"]) ?: 0
                ),
                uricAcidModel = toInt(map["uricAcidModel"]) ?: 0,
                uricAcid = toInt(map["uricAcid"]) ?: 0,
                bloodKetoneModel = toInt(map["bloodKetoneModel"]) ?: 0,
                bloodKetone = combineIntFloat(
                    toInt(map["bloodKetoneInteger"]) ?: 0,
                    toInt(map["bloodKetoneFloat"]) ?: 0
                ),
                bloodFatModel = toInt(map["bloodFatModel"]) ?: 0,
                cholesterol = combineIntFloat(
                    toInt(map["cholesterolInteger"]) ?: 0,
                    toInt(map["cholesterolFloat"]) ?: 0
                ),
                hdlCholesterol = combineIntFloat(
                    toInt(map["highLipoproteinCholesterolInteger"]) ?: 0,
                    toInt(map["highLipoproteinCholesterolFloat"]) ?: 0
                ),
                ldlCholesterol = combineIntFloat(
                    toInt(map["lowLipoproteinCholesterolInteger"]) ?: 0,
                    toInt(map["lowLipoproteinCholesterolFloat"]) ?: 0
                ),
                triglyceride = combineIntFloat(
                    toInt(map["triglycerideCholesterolInteger"]) ?: 0,
                    toInt(map["triglycerideCholesterolFloat"]) ?: 0
                )
            )
        }
    }

    private fun parseSportModeHistory(sdkData: HashMap<*, *>): List<HealthRecord> {
        val dataObj = sdkData["data"] ?: return emptyList()
        val entries = when (dataObj) {
            is List<*> -> dataObj.filterIsInstance<Map<*, *>>()
            is Map<*, *> -> listOf(dataObj)
            else -> return emptyList()
        }

        return entries.mapNotNull { map ->
            val startTime = toLong(map["startTime"]) ?: return@mapNotNull null
            val endTime = toLong(map["endTime"]) ?: 0L
            SportModeRecord(
                recordId = generateId(),
                collectionTime = formatTimestamp(startTime),
                userId = "",
                deviceMac = deviceMac,
                deviceModel = deviceModel,
                startTime = formatTimestamp(startTime),
                endTime = formatTimestamp(endTime),
                steps = toInt(map["sportSteps"]) ?: 0,
                distance = toInt(map["sportDistances"]) ?: 0,
                calories = toInt(map["sportCalories"]) ?: 0,
                sportMode = toInt(map["sportMode"]) ?: 0,
                startMethod = toInt(map["startMethod"]) ?: 0,
                sportHeartRate = toInt(map["sportHeartRate"]) ?: 0,
                sportDurationSeconds = toInt(map["sportTime"]) ?: 0,
                minHeartRate = toInt(map["minHeartRate"]) ?: 0,
                maxHeartRate = toInt(map["maxHeartRate"]) ?: 0,
                sportType = toInt(map["sportType"]) ?: 0,
                taskId = toInt(map["taskId"]) ?: 0,
                gpsLongitude = combineIntFloat(
                    toInt(map["gpsLongitudeInteger"]) ?: 0,
                    toInt(map["gpsLongitudeFloat"]) ?: 0
                ),
                gpsLatitude = combineIntFloat(
                    toInt(map["gpsLatitudeInteger"]) ?: 0,
                    toInt(map["gpsLatitudeFloat"]) ?: 0
                )
            )
        }
    }

    private fun parseBodyDataHistory(sdkData: HashMap<*, *>): List<HealthRecord> {
        val dataObj = sdkData["data"] ?: return emptyList()
        val entries = when (dataObj) {
            is List<*> -> dataObj.filterIsInstance<Map<*, *>>()
            is Map<*, *> -> listOf(dataObj)
            else -> return emptyList()
        }

        return entries.mapNotNull { map ->
            val timestamp = toLong(map["time"]) ?: return@mapNotNull null
            BodyDataRecord(
                recordId = generateId(),
                collectionTime = formatTimestamp(timestamp),
                userId = "",
                deviceMac = deviceMac,
                deviceModel = deviceModel,
                loadIndex = combineIntFloat(
                    toInt(map["loadIndexInteger"]) ?: 0,
                    toInt(map["loadIndexFloat"]) ?: 0
                ),
                hrv = combineIntFloat(
                    toInt(map["hrvInteger"]) ?: 0,
                    toInt(map["hrvFloat"]) ?: 0
                ),
                pressureIndex = combineIntFloat(
                    toInt(map["pressureInteger"]) ?: 0,
                    toInt(map["pressureFloat"]) ?: 0
                ),
                bodyIndex = combineIntFloat(
                    toInt(map["bodyInteger"]) ?: 0,
                    toInt(map["bodyFloat"]) ?: 0
                ),
                sympatheticIndex = combineIntFloat(
                    toInt(map["sympatheticInteger"]) ?: 0,
                    toInt(map["sympatheticFloat"]) ?: 0
                ),
                sdnn = toInt(map["sdn"]) ?: 0,
                maximalOxygenIntake = toInt(map["maximalOxygenIntake"]) ?: 0
            )
        }
    }

    // ── Type conversion helpers ─────────────────────────────────

    private fun toInt(value: Any?): Int? = when (value) {
        is Int -> value
        is Long -> value.toInt()
        is Float -> value.toInt()
        is Double -> value.toInt()
        is Number -> value.toInt()
        is String -> value.toIntOrNull()
        else -> null
    }

    private fun toLong(value: Any?): Long? = when (value) {
        is Long -> value
        is Int -> value.toLong()
        is Float -> value.toLong()
        is Double -> value.toLong()
        is Number -> value.toLong()
        is String -> value.toLongOrNull()
        else -> null
    }

    /** Combine integer + decimal parts into a Double (e.g. 36 + 5 → 36.5). */
    private fun combineIntFloat(intPart: Int, floatPart: Int): Double {
        if (intPart == 0 && floatPart == 0) return 0.0
        return intPart + floatPart / 10.0
    }

    private fun formatTimestamp(epochSeconds: Long): String {
        // SDK timestamps may be in seconds or milliseconds; handle both
        val millis = if (epochSeconds > 1_000_000_000_000L) epochSeconds else epochSeconds * 1000
        return ISO_FMT.format(Date(millis))
    }

    private fun generateId(): String = UUID.randomUUID().toString().take(12)

    // ── Logging / description helpers ───────────────────────────

    private fun describeConnectionState(): String {
        return try {
            val state = YCBTClient.connectState()
            "connectState()=$state (${describeSdkState(state)})"
        } catch (e: Exception) {
            "connectState() threw ${e.javaClass.simpleName}: ${e.message}"
        }
    }

    private fun describeSdkState(state: Int): String = when (state) {
        Constants.BLEState.Disconnect -> "Disconnected"
        Constants.BLEState.Disconnecting -> "Disconnecting"
        Constants.BLEState.Connecting -> "Connecting"
        Constants.BLEState.ReadWriteOK -> "ReadWriteOK"
        else -> "Unknown($state)"
    }

    private fun describeData(data: HashMap<*, *>?): String {
        if (data == null) return "null"
        val sb = StringBuilder("{size=${data.size}")
        for ((k, v) in data.entries.take(6)) {
            val vDesc = when (v) {
                null -> "null"
                is List<*> -> "List[${v.size}]"
                is Map<*, *> -> "Map[${v.size}]"
                is ByteArray -> "byte[${v.size}]"
                else -> v.toString().take(80)
            }
            sb.append(", $k=$vDesc")
        }
        if (data.size > 6) sb.append(", …${data.size - 6} more")
        sb.append("}")
        return sb.toString()
    }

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

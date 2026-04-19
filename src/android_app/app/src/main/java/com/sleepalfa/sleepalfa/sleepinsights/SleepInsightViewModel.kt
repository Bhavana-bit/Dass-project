package com.sleepalfa.sleepalfa.sleepinsights

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.google.firebase.Timestamp
import com.sleepalfa.sleepalfa.BuildConfig
import com.sleepalfa.sleepalfa.api.SleepAlfaApiClient
import com.sleepalfa.sleepalfa.data.CachedHealthRepository
import com.sleepalfa.sleepalfa.data.ingest.TimestampParser
import com.sleepalfa.sleepalfa.sleepinsights.SleepInsight.Disorder
import com.sleepalfa.sleepalfa.sleepinsights.SleepInsight.Severity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class SleepInsightViewModel(application: Application) : AndroidViewModel(application) {

    private val allowSampleInsights = BuildConfig.DEBUG && BuildConfig.ENABLE_SAMPLE_INSIGHTS

    private val _insights = MutableLiveData<List<SleepInsight>>(emptyList())
    val insights: LiveData<List<SleepInsight>> = _insights

    private val _isLoading = MutableLiveData(false)
    val isLoading: LiveData<Boolean> = _isLoading

    private val _hasData = MutableLiveData(true)
    val hasData: LiveData<Boolean> = _hasData

    private val _loadError = MutableLiveData(false)
    val loadError: LiveData<Boolean> = _loadError

    private fun todayDate(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)

    fun loadInsights() {
        viewModelScope.launch {
            _isLoading.value = true
            _loadError.value = false

            // ── Try cache first ──
            val date = todayDate()
            val cachedJson = withContext(Dispatchers.IO) {
                CachedHealthRepository.getCachedInsights(date)
            }
            if (cachedJson != null) {
                val cached = parseInsightsJson(cachedJson)
                if (cached != null) {
                    _hasData.value = true
                    _insights.value = cached
                    _isLoading.value = false
                    return@launch
                }
            }

            // ── Cache miss – fetch from backend ──
            try {
                val payload = withContext(Dispatchers.IO) { buildPayload() }
                when {
                    payload != null -> {
                        val results = withContext(Dispatchers.IO) {
                            fetchInsightsFromBackend(payload)
                        }
                        if (results == null) {
                            _hasData.value = true
                            _loadError.value = true
                            _insights.value = emptyList()
                        } else {
                            _hasData.value = true
                            _insights.value = results
                            // Save to cache
                            withContext(Dispatchers.IO) {
                                CachedHealthRepository.saveInsights(date, insightsToJson(results))
                            }
                        }
                    }
                    allowSampleInsights -> {
                        val results = withContext(Dispatchers.IO) {
                            sampleInsights()
                        }
                        if (results == null) {
                            _hasData.value = true
                            _loadError.value = true
                            _insights.value = emptyList()
                        } else {
                            _hasData.value = results.isNotEmpty()
                            _insights.value = results
                        }
                    }
                    else -> {
                        _hasData.value = false
                        _insights.value = emptyList()
                    }
                }
            } catch (_: Exception) {
                if (allowSampleInsights) {
                    val results = withContext(Dispatchers.IO) { sampleInsights() }
                    if (results == null) {
                        _hasData.value = true
                        _loadError.value = true
                        _insights.value = emptyList()
                    } else {
                        _hasData.value = results.isNotEmpty()
                        _insights.value = results
                    }
                } else {
                    _hasData.value = false
                    _insights.value = emptyList()
                }
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun analyze(
        metrics: NightMetrics,
        record: SleepRecordSummary,
        history: List<HistoryEntry>
    ) {
        viewModelScope.launch {
            _hasData.value = true
            _loadError.value = false
            val results = withContext(Dispatchers.IO) {
                fetchInsightsFromBackend(InsightPayload(metrics, record, history))
            }
            if (results == null) {
                _loadError.value = true
                _insights.value = emptyList()
            } else {
                _insights.value = results
            }
        }
    }

    private suspend fun sampleInsights(): List<SleepInsight>? {
        val payload = loadSamplePayload() ?: InsightPayload(
            metrics = NightMetrics(
                spO2 = 88.0,
                br = 23.0,
                hrAvg = 92.0,
                totalSleepMin = 200,
                deepSleepMin = 15,
                timeInBedMin = 480
            ),
            record = SleepRecordSummary(wakeCount = 7),
            history = listOf(
                HistoryEntry(totalSleepMin = 300, bedtimeMinutes = 1380, wakeTimeMinutes = 420),
                HistoryEntry(totalSleepMin = 310, bedtimeMinutes = 1410, wakeTimeMinutes = 440),
                HistoryEntry(totalSleepMin = 290, bedtimeMinutes = 1350, wakeTimeMinutes = 410),
                HistoryEntry(totalSleepMin = 305, bedtimeMinutes = 1390, wakeTimeMinutes = 430),
                HistoryEntry(totalSleepMin = 295, bedtimeMinutes = 1370, wakeTimeMinutes = 420),
                HistoryEntry(totalSleepMin = 300, bedtimeMinutes = 1380, wakeTimeMinutes = 425),
                HistoryEntry(totalSleepMin = 310, bedtimeMinutes = 1395, wakeTimeMinutes = 435)
            )
        )
        return fetchInsightsFromBackend(payload)
    }

    private fun loadSamplePayload(): InsightPayload? {
        val app = getApplication<Application>()
        val resId = app.resources.getIdentifier("sample_sleep_insights", "raw", app.packageName)
        if (resId == 0) return null

        return runCatching {
            val json = app.resources.openRawResource(resId).bufferedReader().use { it.readText() }
            val root = JSONObject(json)
            val data = root.getJSONObject("data")
            val sleepRecord = root.getJSONObject("sleepRecord")
            val historyArray = root.optJSONArray("history") ?: JSONArray()

            InsightPayload(
                metrics = NightMetrics(
                    spO2 = data.optDouble("SpO2", 0.0),
                    br = data.optDouble("BR", 0.0),
                    hrAvg = data.optDouble("HRavg", 0.0),
                    totalSleepMin = data.optInt("T", 0),
                    deepSleepMin = data.optInt("D", 0),
                    timeInBedMin = data.optInt("TIB", data.optInt("timeInBed", 0))
                ),
                record = SleepRecordSummary(
                    wakeCount = sleepRecord.optInt("wakeCount", sleepRecord.optInt("wake_count", 0))
                ),
                history = List(historyArray.length()) { index ->
                    val item = historyArray.getJSONObject(index)
                    HistoryEntry(
                        totalSleepMin = item.optInt("T", 0),
                        bedtimeMinutes = item.optIntOrNull("bedtimeMinutes"),
                        wakeTimeMinutes = item.optIntOrNull("wakeTimeMinutes")
                    )
                }
            )
        }.getOrNull()
    }

    private suspend fun fetchInsightsFromBackend(payload: InsightPayload): List<SleepInsight>? {
        val response = SleepAlfaApiClient(BuildConfig.BACKEND_URL).getInsights(
            data = payload.toDataJson(),
            sleepRecord = payload.toSleepRecordJson(),
            history = payload.toHistoryJson()
        ) ?: return null

        val items = response.optJSONArray("insights") ?: return emptyList()
        return List(items.length()) { index ->
            val item = items.getJSONObject(index)
            SleepInsight(
                triggered = true,
                severity = item.optString("severity").toSeverity() ?: Severity.ATTENTION,
                disorder = item.optString("disorder").toDisorder() ?: Disorder.INSOMNIA,
                title = item.optString("title"),
                message = item.optString("message"),
                questions = item.optJSONArray("questions").toStringList()
            )
        }
    }

    private data class InsightPayload(
        val metrics: NightMetrics,
        val record: SleepRecordSummary,
        val history: List<HistoryEntry>
    )

    private data class SessionSnapshot(
        val startTime: String,
        val endTime: String,
        val startMillis: Long,
        val endMillis: Long,
        val totalSleepMin: Int,
        val deepSleepMin: Int,
        val wakeCount: Int
    )

    private data class TimedValue(
        val timeMillis: Long,
        val value: Double
    )

    private suspend fun buildPayload(): InsightPayload? {
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val endCal = Calendar.getInstance()
        val endDate = dateFormat.format(endCal.time)
        endCal.add(Calendar.DAY_OF_MONTH, -8)
        val startDate = dateFormat.format(endCal.time)

        val sessions = CachedHealthRepository.getSleepRecordsForDateRange(startDate, endDate)
            .mapNotNull(::mapSession)
            .sortedBy { it.startMillis }
            .takeLast(7)

        if (sessions.isEmpty()) return null

        val latest = sessions.last()
        val history = sessions.map {
            HistoryEntry(
                totalSleepMin = it.totalSleepMin,
                bedtimeMinutes = minutesPastMidnight(it.startMillis),
                wakeTimeMinutes = minutesPastMidnight(it.endMillis)
            )
        }

        val metricStartDate = sessions.first().startTime.take(10)
        val metricEndDate = sessions.last().endTime.take(10)

        val heartRateRecords = fetchMetricValues(metricStartDate, metricEndDate, "HEART_RATE", "heartRate")
        val bloodOxygenRecords = fetchMetricValues(metricStartDate, metricEndDate, "BLOOD_OXYGEN", "spo2")
        val breathingRateRecords = fetchMetricValues(metricStartDate, metricEndDate, "BREATHING_RATE", "breathingRate")

        val metrics = NightMetrics(
            spO2 = averageWithinWindow(bloodOxygenRecords, latest.startMillis, latest.endMillis) ?: 0.0,
            br = averageWithinWindow(breathingRateRecords, latest.startMillis, latest.endMillis) ?: 0.0,
            hrAvg = averageWithinWindow(heartRateRecords, latest.startMillis, latest.endMillis) ?: 0.0,
            totalSleepMin = latest.totalSleepMin,
            deepSleepMin = latest.deepSleepMin,
            timeInBedMin = ((latest.endMillis - latest.startMillis) / 60_000L).toInt()
                .coerceAtLeast(latest.totalSleepMin)
        )

        return InsightPayload(
            metrics = metrics,
            record = SleepRecordSummary(wakeCount = latest.wakeCount),
            history = history
        )
    }

    private suspend fun fetchMetricValues(
        startDate: String,
        endDate: String,
        metricType: String,
        valueKey: String
    ): List<TimedValue> {
        return CachedHealthRepository.getHealthRecordsForDateRange(metricType, startDate, endDate)
            .mapNotNull { record ->
                val timeMillis = extractTimeMillis(record) ?: return@mapNotNull null
                val value = (record[valueKey] as? Number)?.toDouble() ?: return@mapNotNull null
                TimedValue(timeMillis, value)
            }
    }

    private fun extractTimeMillis(record: Map<String, Any?>): Long? {
        val timestamp = record["collectionTimestamp"]
        if (timestamp is Timestamp) return timestamp.toDate().time
        val collectionTime = record["collectionTime"] as? String ?: return null
        return TimestampParser.epochMillis(collectionTime)
    }

    private fun mapSession(record: Map<String, Any?>): SessionSnapshot? {
        val startTime = record["startTime"] as? String ?: return null
        val endTime = record["endTime"] as? String ?: return null
        val startMillis = TimestampParser.epochMillis(startTime) ?: return null
        val endMillis = TimestampParser.epochMillis(endTime)
            ?: (startMillis + (((record["sleepDurationMinutes"] as? Number)?.toLong() ?: 0L) * 60_000L))
        return SessionSnapshot(
            startTime = startTime,
            endTime = endTime,
            startMillis = startMillis,
            endMillis = endMillis,
            totalSleepMin = (record["sleepDurationMinutes"] as? Number)?.toInt()
                ?: (record["durationMinutes"] as? Number)?.toInt()
                ?: 0,
            deepSleepMin = (record["deepSleepMinutes"] as? Number)?.toInt() ?: 0,
            wakeCount = (record["wakeCount"] as? Number)?.toInt()
                ?: (record["wake_count"] as? Number)?.toInt()
                ?: 0
        )
    }

    private fun minutesPastMidnight(timeMillis: Long): Int {
        val calendar = Calendar.getInstance().apply { timeInMillis = timeMillis }
        return (calendar.get(Calendar.HOUR_OF_DAY) * 60) + calendar.get(Calendar.MINUTE)
    }

    private fun averageWithinWindow(
        values: List<TimedValue>,
        startMillis: Long,
        endMillis: Long
    ): Double? {
        val matching = values.filter { it.timeMillis in startMillis..endMillis }.map { it.value }
        return if (matching.isEmpty()) null else matching.average()
    }

    private fun InsightPayload.toDataJson(): JSONObject = JSONObject().apply {
        put("SpO2", metrics.spO2)
        put("BR", metrics.br)
        put("HRavg", metrics.hrAvg)
        put("T", metrics.totalSleepMin)
        put("D", metrics.deepSleepMin)
        put("TIB", metrics.timeInBedMin)
    }

    private fun InsightPayload.toSleepRecordJson(): JSONObject = JSONObject().apply {
        put("wakeCount", record.wakeCount)
    }

    private fun InsightPayload.toHistoryJson(): JSONArray = JSONArray().apply {
        history.forEach { entry ->
            put(JSONObject().apply {
                put("T", entry.totalSleepMin)
                entry.bedtimeMinutes?.let { put("bedtimeMinutes", it) }
                entry.wakeTimeMinutes?.let { put("wakeTimeMinutes", it) }
            })
        }
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return List(length()) { index -> optString(index) }
    }

    private fun JSONObject.optIntOrNull(name: String): Int? =
        if (has(name) && !isNull(name)) getInt(name) else null

    private fun String.toSeverity(): Severity? = when (lowercase(Locale.US)) {
        "urgent" -> Severity.URGENT
        "attention" -> Severity.ATTENTION
        "well" -> Severity.WELL
        else -> null
    }

    private fun String.toDisorder(): Disorder? = when (lowercase(Locale.US)) {
        "apnea" -> Disorder.APNEA
        "insomnia" -> Disorder.INSOMNIA
        else -> null
    }

    // ── Insight JSON serialization for cache ────────────────────

    private fun insightsToJson(insights: List<SleepInsight>): String {
        val arr = JSONArray()
        insights.forEach { insight ->
            arr.put(JSONObject().apply {
                put("severity", insight.severity.name.lowercase(Locale.US))
                put("disorder", insight.disorder.name.lowercase(Locale.US))
                put("title", insight.title)
                put("message", insight.message)
                put("questions", JSONArray(insight.questions))
            })
        }
        return arr.toString()
    }

    private fun parseInsightsJson(json: String): List<SleepInsight>? {
        return runCatching {
            val arr = JSONArray(json)
            List(arr.length()) { i ->
                val obj = arr.getJSONObject(i)
                SleepInsight(
                    triggered = true,
                    severity = obj.optString("severity").toSeverity() ?: Severity.ATTENTION,
                    disorder = obj.optString("disorder").toDisorder() ?: Disorder.INSOMNIA,
                    title = obj.optString("title"),
                    message = obj.optString("message"),
                    questions = obj.optJSONArray("questions").toStringList()
                )
            }
        }.getOrNull()
    }
}

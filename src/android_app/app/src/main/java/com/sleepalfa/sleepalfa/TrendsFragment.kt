package com.sleepalfa.sleepalfa

import android.os.Bundle
import android.text.Html
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.sleepalfa.sleepalfa.api.SleepAlfaApiClient
import com.sleepalfa.sleepalfa.data.FirestoreHealthRepository
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

class TrendsFragment : Fragment(R.layout.fragment_trends) {

    private enum class Period { DAY, WEEK, MONTH, YEAR }

    private var currentPeriod: Period = Period.DAY
    private val calendar: Calendar = Calendar.getInstance()
    private val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    /** Default optimal sleep target in minutes (8 hours). */
    private val toptMinutes = 480.0
    private val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US)

    /** Dummy population distribution for sleep scores: mean=70, σ=12. */
    private val popMean = 70.0
    private val popSd = 12.0

    private lateinit var tabs: List<TextView>
    private lateinit var sectionDayScore: View
    private lateinit var scoreRingView: SleepScoreRingView
    private lateinit var bellCurveView: BellCurveView
    private lateinit var phaseHypnogram: SleepPhaseChartView
    private lateinit var phaseStackedBars: TrendsStackedBarChartView
    private lateinit var cardScoreChart: View
    private lateinit var debtBarChart: TrendsSleepDebtChartView
    private lateinit var dayPhaseDurations: View
    private lateinit var aggregateLegend: View
    private lateinit var btnDateNext: ImageView

    private lateinit var txtDateRange: TextView
    private lateinit var txtDebtValue: TextView
    private lateinit var txtScoreSummary: TextView
    private lateinit var txtBedtimeVar: TextView
    private lateinit var txtWaketimeVar: TextView
    private lateinit var txtPercentile: TextView

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val tabDay = view.findViewById<TextView>(R.id.tab_day)
        val tabWeek = view.findViewById<TextView>(R.id.tab_week)
        val tabMonth = view.findViewById<TextView>(R.id.tab_month)
        val tabYear = view.findViewById<TextView>(R.id.tab_year)
        tabs = listOf(tabDay, tabWeek, tabMonth, tabYear)

        sectionDayScore = view.findViewById(R.id.section_day_score)
        scoreRingView = view.findViewById(R.id.score_ring_view)
        bellCurveView = view.findViewById(R.id.bell_curve_view)
        phaseHypnogram = view.findViewById(R.id.phase_hypnogram)
        phaseStackedBars = view.findViewById(R.id.phase_stacked_bars)
        cardScoreChart = view.findViewById(R.id.card_score_chart)
        debtBarChart = view.findViewById(R.id.debt_bar_chart)
        dayPhaseDurations = view.findViewById(R.id.day_phase_durations)
        aggregateLegend = view.findViewById(R.id.aggregate_legend)
        btnDateNext = view.findViewById(R.id.btn_date_next)

        txtDateRange = view.findViewById(R.id.txt_date_range)
        txtDebtValue = view.findViewById(R.id.txt_debt_value)
        txtScoreSummary = view.findViewById(R.id.txt_score_summary)
        txtBedtimeVar = view.findViewById(R.id.txt_bedtime_variance)
        txtWaketimeVar = view.findViewById(R.id.txt_waketime_variance)
        txtPercentile = view.findViewById(R.id.txt_day_score_percentile)

        tabDay.setOnClickListener { switchPeriod(Period.DAY) }
        tabWeek.setOnClickListener { switchPeriod(Period.WEEK) }
        tabMonth.setOnClickListener { switchPeriod(Period.MONTH) }
        tabYear.setOnClickListener { switchPeriod(Period.YEAR) }

        view.findViewById<ImageView>(R.id.btn_date_prev).setOnClickListener { navigateDate(-1) }
        btnDateNext.setOnClickListener { navigateDate(+1) }

        val toast = {
            Toast.makeText(requireContext(), R.string.trends_coming_soon, Toast.LENGTH_SHORT).show()
        }
        view.findViewById<TextView>(R.id.btn_export_pdf).setOnClickListener { toast() }
        view.findViewById<TextView>(R.id.btn_export_csv).setOnClickListener { toast() }
        view.findViewById<TextView>(R.id.btn_email_report).setOnClickListener { toast() }

        loadConsistency()
        loadHealthSparklines()

        switchPeriod(Period.DAY)
    }

    private fun switchPeriod(p: Period) {
        currentPeriod = p
        calendar.timeInMillis = System.currentTimeMillis()
        updateTabStyles()
        updateDateLabel()
        updateDateNavVisibility()
        updateChartsForPeriod()
    }

    private fun navigateDate(delta: Int) {
        val tentative = calendar.clone() as Calendar
        when (currentPeriod) {
            Period.DAY -> tentative.add(Calendar.DAY_OF_MONTH, delta)
            Period.WEEK -> tentative.add(Calendar.WEEK_OF_YEAR, delta)
            Period.MONTH -> tentative.add(Calendar.MONTH, delta)
            Period.YEAR -> tentative.add(Calendar.YEAR, delta)
        }
        if (tentative.after(Calendar.getInstance())) return
        calendar.timeInMillis = tentative.timeInMillis
        updateDateLabel()
        updateDateNavVisibility()
        updateChartsForPeriod()
    }

    private fun updateDateNavVisibility() {
        val now = Calendar.getInstance()
        val atCurrent = when (currentPeriod) {
            Period.DAY -> isSameDay(calendar, now)
            Period.WEEK -> isSameWeek(calendar, now)
            Period.MONTH -> calendar.get(Calendar.YEAR) == now.get(Calendar.YEAR)
                    && calendar.get(Calendar.MONTH) == now.get(Calendar.MONTH)
            Period.YEAR -> calendar.get(Calendar.YEAR) == now.get(Calendar.YEAR)
        }
        btnDateNext.alpha = if (atCurrent) 0.25f else 1f
        btnDateNext.isEnabled = !atCurrent
    }

    private fun isSameDay(a: Calendar, b: Calendar) =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

    private fun isSameWeek(a: Calendar, b: Calendar) =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.WEEK_OF_YEAR) == b.get(Calendar.WEEK_OF_YEAR)

    private fun updateTabStyles() {
        val ctx = requireContext()
        val selectedTab = when (currentPeriod) {
            Period.DAY -> R.id.tab_day
            Period.WEEK -> R.id.tab_week
            Period.MONTH -> R.id.tab_month
            Period.YEAR -> R.id.tab_year
        }
        for (tab in tabs) {
            val isSelected = tab.id == selectedTab
            tab.setBackgroundResource(if (isSelected) R.drawable.bg_chip_selected else 0)
            tab.setTextColor(
                ContextCompat.getColor(
                    ctx, if (isSelected) R.color.white else R.color.text_secondary
                )
            )
            tab.typeface = resources.getFont(
                if (isSelected) R.font.inter_semibold else R.font.inter
            )
        }
    }

    private fun updateDateLabel() {
        txtDateRange.text = when (currentPeriod) {
            Period.DAY -> SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(calendar.time)
            Period.MONTH -> SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(calendar.time)
            Period.YEAR -> SimpleDateFormat("yyyy", Locale.getDefault()).format(calendar.time)
            Period.WEEK -> {
                val c = calendar.clone() as Calendar
                c.set(Calendar.DAY_OF_WEEK, c.firstDayOfWeek)
                val fmt = SimpleDateFormat("dd/MM", Locale.getDefault())
                val start = fmt.format(c.time)
                c.add(Calendar.DAY_OF_MONTH, 6)
                val end = fmt.format(c.time)
                "$start - $end"
            }
        }
    }

    private fun updateChartsForPeriod() {
        when (currentPeriod) {
            Period.DAY -> showDayView()
            Period.WEEK -> showAggregateView(7)
            Period.MONTH -> showAggregateView(30)
            Period.YEAR -> showAggregateView(12)
        }
    }

    // ── Day view ────────────────────────────────────────────────

    private fun showDayView() {
        sectionDayScore.visibility = View.VISIBLE
        phaseHypnogram.visibility = View.VISIBLE
        phaseStackedBars.visibility = View.GONE
        cardScoreChart.visibility = View.GONE
        debtBarChart.visibility = View.GONE
        dayPhaseDurations.visibility = View.VISIBLE
        aggregateLegend.visibility = View.GONE

        val dash = getString(R.string.dash_value)
        scoreRingView.score = 0
        bellCurveView.percentile = 50
        txtPercentile.text = ""
        txtDebtValue.text = dash
        requireView().findViewById<TextView>(R.id.txt_debt_subtitle).text =
            getString(R.string.trends_debt_based_on_goal)

        val dateStr = dateFmt.format(calendar.time)

        viewLifecycleOwner.lifecycleScope.launch {
            if (!isAdded) return@launch

            // Load sleep score (cached or lazy-computed)
            try {
                val result = SleepAlfaApiClient(BuildConfig.BACKEND_URL).getSleepScore(dateStr)
                if (result != null && result.first > 0) {
                    scoreRingView.score = result.first
                    val pct = scoreToPercentile(result.first)
                    bellCurveView.percentile = pct
                    txtPercentile.text = "You slept better than $pct% of people"
                }
            } catch (_: Exception) { /* keep dash */ }

            // Load sleep phases for this day
            try {
                val sleepRecords = FirestoreHealthRepository.getSleepRecordsForDateRange(dateStr, dateStr)
                if (sleepRecords.isNotEmpty()) {
                    val phases = buildHypnogramFromRecords(sleepRecords)
                    if (phases.isNotEmpty()) {
                        phaseHypnogram.setPhaseData(phases)
                    }

                    // Compute phase durations
                    var deepMin = 0; var lightMin = 0; var remMin = 0; var totalMin = 0
                    for (rec in sleepRecords) {
                        deepMin += (rec["deepSleepMinutes"] as? Number)?.toInt() ?: 0
                        lightMin += (rec["lightSleepMinutes"] as? Number)?.toInt() ?: 0
                        remMin += (rec["remMinutes"] as? Number)?.toInt() ?: 0
                        totalMin += (rec["sleepDurationMinutes"] as? Number)?.toInt() ?: 0
                    }
                    val awakeMin = recs.sumOf { (it["wakeMinutes"] as? Number)?.toInt() ?: 0 }
                    requireView().findViewById<TextView>(R.id.txt_day_deep).text = formatMinutes(deepMin)
                    requireView().findViewById<TextView>(R.id.txt_day_light).text = formatMinutes(lightMin)
                    requireView().findViewById<TextView>(R.id.txt_day_rem).text = formatMinutes(remMin)
                    requireView().findViewById<TextView>(R.id.txt_day_awake).text = formatMinutes(awakeMin)

                    // Sleep debt for this night
                    val debtHours = (toptMinutes - totalMin) / 60.0
                    txtDebtValue.text = "%.1fh".format(abs(debtHours))
                    txtDebtValue.setTextColor(
                        ContextCompat.getColor(
                            requireContext(),
                            if (debtHours > 0) R.color.semantic_danger else R.color.success_border
                        )
                    )
                }
            } catch (_: Exception) { /* keep defaults */ }
        }
    }

    // ── Aggregate views (Week / Month / Year) ───────────────────

    private fun showAggregateView(barCount: Int) {
        sectionDayScore.visibility = View.GONE
        phaseHypnogram.visibility = View.GONE
        phaseStackedBars.visibility = View.VISIBLE
        cardScoreChart.visibility = View.VISIBLE
        debtBarChart.visibility = View.VISIBLE
        dayPhaseDurations.visibility = View.GONE
        aggregateLegend.visibility = View.VISIBLE

        val dash = getString(R.string.dash_value)
        txtDebtValue.text = dash
        txtScoreSummary.text = ""

        viewLifecycleOwner.lifecycleScope.launch {
            if (!isAdded) return@launch

            val (startDate, endDate, labels, visibleIndices, dateBuckets) = buildDateRange(barCount)

            // Load sleep records for the entire range
            val allSleepRecords = try {
                FirestoreHealthRepository.getSleepRecordsForDateRange(startDate, endDate)
            } catch (_: Exception) { emptyList() }

            // Group records by date bucket
            val recordsByBucket = groupRecordsByBucket(allSleepRecords, dateBuckets)

            // Build stacked bar data
            val bars = dateBuckets.mapIndexed { i, _ ->
                val recs = recordsByBucket[i]
                if (recs.isNullOrEmpty()) {
                    TrendsStackedBarChartView.BarData(labels[i], 0, 0, 0, 0)
                } else {
                    var deep = 0; var light = 0; var rem = 0; var awake = 0
                    for (r in recs) {
                        deep += (r["deepSleepMinutes"] as? Number)?.toInt() ?: 0
                        light += (r["lightSleepMinutes"] as? Number)?.toInt() ?: 0
                        rem += (r["remMinutes"] as? Number)?.toInt() ?: 0
                        awake += (r["wakeMinutes"] as? Number)?.toInt() ?: 0
                    }
                    if (barCount == 12) {
                        // Year view: average per day in the month
                        val days = recs.map { dateFromRecord(it) }
                            .distinct().size.coerceAtLeast(1)
                        TrendsStackedBarChartView.BarData(labels[i], deep / days, light / days, rem / days, awake / days)
                    } else {
                        TrendsStackedBarChartView.BarData(labels[i], deep, light, rem, awake)
                    }
                }
            }
            if (isAdded) phaseStackedBars.setData(bars, visibleIndices)

            // Load scores from cache, lazy-fill gaps via batch API
            val scoreChart = requireView().findViewById<TrendsSleepScoreChartView>(R.id.score_line_chart)
            val cachedScores = try {
                FirestoreHealthRepository.getCachedSleepScores(startDate, endDate)
            } catch (_: Exception) { emptyMap() }

            // Build per-bucket scores
            val bucketScores = FloatArray(dateBuckets.size) { 0f }
            val missingDates = mutableListOf<String>()

            for ((i, bucket) in dateBuckets.withIndex()) {
                val datesInBucket = bucket.filter { cachedScores.containsKey(it) }
                if (datesInBucket.isNotEmpty()) {
                    bucketScores[i] = datesInBucket.map { cachedScores[it]!!.first.toFloat() }.average().toFloat()
                } else {
                    // Collect missing dates for batch API call
                    missingDates.addAll(bucket.filter { it !in cachedScores })
                }
            }

            // Lazy-fill: batch-fetch missing scores (max 7 at a time)
            if (missingDates.isNotEmpty()) {
                val fetchedScores = mutableMapOf<String, Int>()
                try {
                    for (chunk in missingDates.distinct().chunked(7)) {
                        val results = SleepAlfaApiClient(BuildConfig.BACKEND_URL)
                            .batchSleepScore(chunk)
                        results?.forEach { (date, score, _) ->
                            if (score > 0) fetchedScores[date] = score
                        }
                    }
                } catch (_: Exception) { /* partial data is fine */ }

                // Re-compute bucket scores with newly fetched data
                val allScores = cachedScores.mapValues { it.value.first } + fetchedScores
                for ((i, bucket) in dateBuckets.withIndex()) {
                    val datesWithData = bucket.filter { allScores.containsKey(it) && allScores[it]!! > 0 }
                    if (datesWithData.isNotEmpty()) {
                        bucketScores[i] = datesWithData.map { allScores[it]!!.toFloat() }.average().toFloat()
                    }
                }
            }

            if (isAdded) {
                scoreChart.setData(bucketScores, labels, visibleIndices)

                val nonZero = bucketScores.filter { it > 0f }
                if (nonZero.isNotEmpty()) {
                    val avg = nonZero.average().toInt()
                    val best = nonZero.max().toInt()
                    val worst = nonZero.min().toInt()
                    txtScoreSummary.text = Html.fromHtml(
                        getString(R.string.trends_avg_best_worst, avg, best, worst),
                        Html.FROM_HTML_MODE_LEGACY
                    )
                }

                // Sleep debt per bucket
                val debts = FloatArray(dateBuckets.size) { i ->
                    val recs = recordsByBucket[i]
                    if (recs.isNullOrEmpty()) 0f
                    else {
                        val totalSleepMin = recs.sumOf { (it["sleepDurationMinutes"] as? Number)?.toInt() ?: 0 }
                        val daysCount = if (barCount == 12) {
                            recs.map { dateFromRecord(it) }.distinct().size.coerceAtLeast(1)
                        } else 1
                        ((toptMinutes * daysCount - totalSleepMin) / 60.0).toFloat()
                    }
                }
                debtBarChart.setData(debts, labels, visibleIndices)

                val cumulative = debts.sum()
                txtDebtValue.text = "%.1fh".format(abs(cumulative))
                txtDebtValue.setTextColor(
                    ContextCompat.getColor(
                        requireContext(),
                        if (cumulative >= 0f) R.color.semantic_danger else R.color.success_border
                    )
                )
                requireView().findViewById<TextView>(R.id.txt_debt_subtitle).text = when (currentPeriod) {
                    Period.WEEK -> getString(R.string.trends_cumulative_week)
                    Period.MONTH -> getString(R.string.trends_cumulative_month)
                    Period.YEAR -> getString(R.string.trends_cumulative_year)
                    else -> getString(R.string.trends_debt_based_on_goal)
                }
            }
        }
    }

    // ── Date range helpers ───────────────────────────────────────

    /**
     * Build the date range, labels, and date buckets for aggregate views.
     * Each "bucket" is a list of YYYY-MM-DD strings that map to one bar.
     */
    private data class DateRangeInfo(
        val startDate: String,
        val endDate: String,
        val labels: List<String>,
        val visibleIndices: Set<Int>?,
        val dateBuckets: List<List<String>>
    )

    private fun buildDateRange(barCount: Int): DateRangeInfo {
        val c = calendar.clone() as Calendar
        return when (barCount) {
            7 -> {
                // Week: 7 individual days
                c.set(Calendar.DAY_OF_WEEK, c.firstDayOfWeek)
                val dayNames = listOf("M", "T", "W", "T", "F", "S", "S")
                val buckets = (0 until 7).map { i ->
                    val d = c.clone() as Calendar
                    d.add(Calendar.DAY_OF_MONTH, i)
                    listOf(dateFmt.format(d.time))
                }
                DateRangeInfo(buckets.first().first(), buckets.last().last(), dayNames, null, buckets)
            }
            30 -> {
                // Month: 30 individual days ending at calendar date
                val buckets = (29 downTo 0).map { daysAgo ->
                    val d = c.clone() as Calendar
                    d.add(Calendar.DAY_OF_MONTH, -daysAgo)
                    listOf(dateFmt.format(d.time))
                }
                val labels = buckets.mapIndexed { i, b ->
                    b.first().substring(8).trimStart('0')
                }
                DateRangeInfo(buckets.first().first(), buckets.last().last(), labels, setOf(0, 6, 13, 20, 29), buckets)
            }
            12 -> {
                // Year: 12 months
                val year = c.get(Calendar.YEAR)
                val monthNames = listOf("J", "F", "M", "A", "M", "J", "J", "A", "S", "O", "N", "D")
                val buckets = (0 until 12).map { month ->
                    val mc = Calendar.getInstance()
                    mc.set(year, month, 1)
                    val daysInMonth = mc.getActualMaximum(Calendar.DAY_OF_MONTH)
                    (1..daysInMonth).map { day ->
                        String.format("%04d-%02d-%02d", year, month + 1, day)
                    }
                }
                DateRangeInfo(
                    String.format("%04d-01-01", year),
                    String.format("%04d-12-31", year),
                    monthNames, null, buckets
                )
            }
            else -> {
                val labels = List(barCount) { (it + 1).toString() }
                val buckets = (barCount - 1 downTo 0).map { daysAgo ->
                    val d = c.clone() as Calendar
                    d.add(Calendar.DAY_OF_MONTH, -daysAgo)
                    listOf(dateFmt.format(d.time))
                }
                DateRangeInfo(buckets.first().first(), buckets.last().last(), labels, null, buckets)
            }
        }
    }

    /** Group sleep records into the corresponded date bucket indices. */
    private fun groupRecordsByBucket(
        records: List<Map<String, Any?>>,
        dateBuckets: List<List<String>>
    ): Map<Int, List<Map<String, Any?>>> {
        // Build reverse lookup: date -> bucket index
        val dateToIndex = mutableMapOf<String, Int>()
        for ((i, bucket) in dateBuckets.withIndex()) {
            for (d in bucket) dateToIndex[d] = i
        }
        return records
            .groupBy { rec -> dateToIndex[dateFromRecord(rec)] ?: -1 }
            .filterKeys { it >= 0 }
    }

    // ── Consistency section ──────────────────────────────────────

    private fun loadConsistency() {
        viewLifecycleOwner.lifecycleScope.launch {
            if (!isAdded) return@launch
            val view = requireView()
            val heatmap = view.findViewById<TrendsConsistencyHeatmapView>(R.id.consistency_heatmap)

            try {
                val endDate = dateFmt.format(Calendar.getInstance().time)
                val startCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, -27) }
                val startDate = dateFmt.format(startCal.time)

                val sleepRecords = FirestoreHealthRepository.getSleepRecordsForDateRange(startDate, endDate)

                if (sleepRecords.isEmpty()) {
                    heatmap.setGrid(List(4) { FloatArray(7) { 0f } })
                    txtBedtimeVar.text = Html.fromHtml(
                        getString(R.string.trends_bedtime_variance, 0), Html.FROM_HTML_MODE_LEGACY
                    )
                    txtWaketimeVar.text = Html.fromHtml(
                        getString(R.string.trends_waketime_variance, 0), Html.FROM_HTML_MODE_LEGACY
                    )
                    return@launch
                }

                // Compute bedtime and waketime variance
                val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US)
                val bedtimes = mutableListOf<Long>()
                val waketimes = mutableListOf<Long>()

                for (rec in sleepRecords) {
                    val startTime = rec["startTime"] as? String ?: continue
                    val endTime = rec["endTime"] as? String ?: continue
                    try {
                        val startDate2 = isoFmt.parse(startTime)
                        val endDate2 = isoFmt.parse(endTime)
                        if (startDate2 != null) bedtimes.add(minuteOfDay(startDate2.time))
                        if (endDate2 != null) waketimes.add(minuteOfDay(endDate2.time))
                    } catch (_: Exception) { }
                }

                val bedtimeVarMin = if (bedtimes.size >= 2) stdDev(bedtimes).toInt() else 0
                val waketimeVarMin = if (waketimes.size >= 2) stdDev(waketimes).toInt() else 0

                txtBedtimeVar.text = Html.fromHtml(
                    getString(R.string.trends_bedtime_variance, bedtimeVarMin), Html.FROM_HTML_MODE_LEGACY
                )
                txtWaketimeVar.text = Html.fromHtml(
                    getString(R.string.trends_waketime_variance, waketimeVarMin), Html.FROM_HTML_MODE_LEGACY
                )

                // Build 4x7 heatmap from sleep quality (sleep efficiency as 0-1)
                val grid = List(4) { FloatArray(7) { 0f } }
                val byDate = sleepRecords.groupBy { dateFromRecord(it) }
                val sortedDates = byDate.keys.sorted().takeLast(28)
                for ((idx, date) in sortedDates.withIndex()) {
                    val recs = byDate[date] ?: continue
                    val totalSleep = recs.sumOf { (it["sleepDurationMinutes"] as? Number)?.toInt() ?: 0 }
                    val quality = (totalSleep / toptMinutes).toFloat().coerceIn(0f, 1f)
                    val row = idx / 7
                    val col = idx % 7
                    if (row < 4 && col < 7) grid[row][col] = quality
                }
                heatmap.setGrid(grid)

            } catch (_: Exception) {
                heatmap.setGrid(List(4) { FloatArray(7) { 0f } })
            }
        }
    }

    // ── Health sparklines ───────────────────────────────────────

    private fun loadHealthSparklines() {
        viewLifecycleOwner.lifecycleScope.launch {
            if (!isAdded) return@launch
            val view = requireView()

            val red = 0xFFE04848.toInt()
            val teal = 0xFF38B0A8.toInt()
            val purple = 0xFF9A8CF0.toInt()
            val yellow = 0xFFF8C860.toInt()
            val orange = 0xFFF08848.toInt()

            // Heart Rate
            loadSparkline(view, "HEART_RATE", R.id.spark_hr, R.id.txt_hr_value, R.id.txt_hr_trend,
                red, { (it["heartRate"] as? Number)?.toFloat() }, { v -> "${v.toInt()} bpm" })

            // Blood Pressure
            loadBpSparkline(view)

            // SpO2
            loadSparkline(view, "BLOOD_OXYGEN", R.id.spark_spo2, R.id.txt_spo2_value, R.id.txt_spo2_trend,
                teal, { (it["spo2"] as? Number)?.toFloat() }, { v -> "${v.toInt()}%" })

            // Stress (from HRV)
            loadStressSparkline(view, yellow)

            // Steps
            loadSparkline(view, "SPORT", R.id.spark_steps, R.id.txt_steps_value, R.id.txt_steps_trend,
                purple, { (it["steps"] as? Number)?.toFloat() }, { v ->
                    val s = v.toInt()
                    if (s >= 1000) "%,d".format(s) else s.toString()
                })

            // Temperature
            loadSparkline(view, "TEMPERATURE", R.id.spark_temp, R.id.txt_temp_value, R.id.txt_temp_trend,
                orange, { (it["temperature"] as? Number)?.toFloat() }, { v -> "%.1f°C".format(v) })
        }
    }

    private suspend fun loadSparkline(
        view: View,
        metricType: String,
        sparkId: Int,
        valueId: Int,
        trendId: Int,
        color: Int,
        extractValue: (Map<String, Any?>) -> Float?,
        formatValue: (Float) -> String
    ) {
        try {
            val daily = FirestoreHealthRepository.getDailyMetricValues(metricType, 7)
            val values = daily.mapNotNull { extractValue(it.second) }
            if (values.isNotEmpty()) {
                view.findViewById<MiniSparklineView>(sparkId)
                    .setData(values.toFloatArray(), color)
                view.findViewById<TextView>(valueId).text = formatValue(values.last())
                view.findViewById<TextView>(trendId).text = trendText(values)
            }
        } catch (_: Exception) { /* keep defaults */ }
    }

    private suspend fun loadBpSparkline(view: View) {
        val red = 0xFFE04848.toInt()
        try {
            val daily = FirestoreHealthRepository.getDailyMetricValues("BLOOD_PRESSURE", 7)
            val systolics = daily.mapNotNull { (it.second["systolic"] as? Number)?.toFloat() }
            val diastolics = daily.mapNotNull { (it.second["diastolic"] as? Number)?.toFloat() }
            if (systolics.isNotEmpty()) {
                view.findViewById<MiniSparklineView>(R.id.spark_bp)
                    .setData(systolics.toFloatArray(), red)
                val latestSys = systolics.last().toInt()
                val latestDia = diastolics.lastOrNull()?.toInt() ?: 0
                view.findViewById<TextView>(R.id.txt_bp_value).text = "$latestSys/$latestDia"
                view.findViewById<TextView>(R.id.txt_bp_trend).text = trendText(systolics)
            }
        } catch (_: Exception) { /* keep defaults */ }
    }

    private suspend fun loadStressSparkline(view: View, color: Int) {
        try {
            val daily = FirestoreHealthRepository.getDailyMetricValues("HRV", 7)
            val hrvValues = daily.mapNotNull { (it.second["hrv"] as? Number)?.toFloat() }
            if (hrvValues.isNotEmpty()) {
                view.findViewById<MiniSparklineView>(R.id.spark_stress)
                    .setData(hrvValues.toFloatArray(), color)
                val latest = hrvValues.last()
                val label = when {
                    latest < 30f -> "High"
                    latest < 50f -> "Medium"
                    else -> "Low"
                }
                view.findViewById<TextView>(R.id.txt_stress_value).text = label
                if (hrvValues.size >= 2) {
                    val prev = hrvValues[hrvValues.size - 2]
                    val trendLabel = when {
                        latest > prev + 2 -> "↓ Improving"    // Higher HRV = lower stress
                        latest < prev - 2 -> "↑ Rising"
                        else -> "↔ Stable"
                    }
                    view.findViewById<TextView>(R.id.txt_stress_trend).text = trendLabel
                }
            }
        } catch (_: Exception) { /* keep defaults */ }
    }

    // ── Helpers ──────────────────────────────────────────────────

    private fun buildHypnogramFromRecords(records: List<Map<String, Any?>>): List<SleepPhaseChartView.Phase> {
        val phases = mutableListOf<SleepPhaseChartView.Phase>()

        for (rec in records) {
            val phaseList = rec["sleepPhases"] as? List<*> ?: continue
            for (phaseObj in phaseList) {
                val phase = phaseObj as? Map<*, *> ?: continue
                val type = phase["type"] as? String ?: continue
                val durMin = (phase["durationMinutes"] as? Number)?.toInt() ?: continue
                // startTimestamp may be a numeric epoch ms OR an ISO-8601 string
                val startTs: Long = when (val raw = phase["startTimestamp"]) {
                    is Number -> raw.toLong()
                    is String -> try { isoFmt.parse(raw)?.time ?: 0L } catch (_: Exception) { 0L }
                    else -> 0L
                }
                phases.add(SleepPhaseChartView.Phase(type, durMin, startTs))
            }
        }
        return phases.sortedBy { it.startTimeMs }
    }

    private fun formatMinutes(min: Int): String {
        val h = min / 60
        val m = min % 60
        return if (h > 0) "${h}h ${m}m" else "${m}m"
    }

    /**
     * Convert a sleep score to a percentile using a dummy population
     * distribution N(μ=70, σ=12).  Uses the standard normal CDF
     * approximation (Abramowitz & Stegun 26.2.17).
     */
    private fun scoreToPercentile(score: Int): Int {
        val z = (score - popMean) / popSd
        val pct = (normalCdf(z) * 100).toInt()
        return pct.coerceIn(1, 99)
    }

    /** Standard normal CDF Φ(z) via rational approximation, |error| < 7.5e-8. */
    private fun normalCdf(z: Double): Double {
        if (z < -8.0) return 0.0
        if (z > 8.0) return 1.0
        val a = abs(z)
        val t = 1.0 / (1.0 + 0.2316419 * a)
        val d = 0.3989422804014327 * exp(-a * a / 2.0)  // (1/√2π)·e^(-z²/2)
        val p = d * t * (0.3193815 + t * (-0.3565638 + t * (1.781478 + t * (-1.821256 + t * 1.330274))))
        return if (z > 0) 1.0 - p else p
    }

    private fun trendText(values: List<Float>): String {
        if (values.size < 2) return ""
        val latest = values.last()
        val prev = values[values.size - 2]
        val diff = latest - prev
        val pct = if (prev != 0f) abs(diff / prev * 100).toInt() else 0
        return when {
            diff > 0.5f -> "↑ $pct%"
            diff < -0.5f -> "↓ $pct%"
            else -> "↔ Stable"
        }
    }

    /** Extract minute-of-day from epoch millis, wrapping late-night bedtimes past midnight. */
    private fun minuteOfDay(epochMillis: Long): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = epochMillis }
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        // Shift late-night bedtimes (after 6pm) to negative for correct variance calc
        val m = hour * 60 + minute
        return if (m >= 1080) (m - 1440).toLong() else m.toLong()  // 18:00 = 1080
    }

    private fun stdDev(values: List<Long>): Double {
        if (values.size < 2) return 0.0
        val mean = values.average()
        val variance = values.sumOf { (it - mean) * (it - mean) } / values.size
        return sqrt(variance)
    }

    /** Extract YYYY-MM-DD date from a record. */
    private fun dateFromRecord(rec: Map<String, Any?>): String =
        (rec["collectionDate"] as? String)
            ?: (rec["collectionTime"] as? String)?.take(10)
            ?: (rec["startTime"] as? String)?.take(10) ?: ""
}

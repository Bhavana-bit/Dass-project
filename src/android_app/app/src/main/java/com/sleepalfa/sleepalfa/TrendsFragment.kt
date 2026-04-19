package com.sleepalfa.sleepalfa

import android.os.Bundle
import android.text.Html
import android.util.Log
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.sleepalfa.sleepalfa.data.CachedHealthRepository
import com.sleepalfa.sleepalfa.data.FirestoreHealthRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

class TrendsFragment : Fragment(R.layout.fragment_trends) {

    private enum class Period { DAY, WEEK, MONTH, YEAR }

    private var currentPeriod: Period = Period.DAY
    private val calendar: Calendar = Calendar.getInstance()
    private val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val utcDateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }

    /** Default optimal sleep target in minutes (8 hours). */
    private val toptMinutes = 480.0
    private val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US)

    /** Dummy population distribution for sleep scores: mean=50, σ=15. */
    private val popMean = 50.0
    private val popSd = 15.0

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
    private var chartJob: Job? = null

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

        switchPeriod(Period.DAY)
    }

    private fun switchPeriod(p: Period) {
        currentPeriod = p
        calendar.timeInMillis = System.currentTimeMillis()
        // Day view shows sleep nights — latest complete night is yesterday
        if (p == Period.DAY) calendar.add(Calendar.DAY_OF_MONTH, -1)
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
        val maxDate = Calendar.getInstance()
        // Day view: latest is yesterday (last complete sleep night)
        if (currentPeriod == Period.DAY) maxDate.add(Calendar.DAY_OF_MONTH, -1)
        if (tentative.after(maxDate)) return
        calendar.timeInMillis = tentative.timeInMillis
        updateDateLabel()
        updateDateNavVisibility()
        updateChartsForPeriod()
    }

    private fun updateDateNavVisibility() {
        val now = Calendar.getInstance()
        val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, -1) }
        val atCurrent = when (currentPeriod) {
            Period.DAY -> isSameDay(calendar, yesterday)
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
        chartJob?.cancel()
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

        // Clear previous day's data so stale values never linger
        phaseHypnogram.setPhaseData(emptyList())
        requireView().findViewById<TextView>(R.id.txt_day_deep).text = dash
        requireView().findViewById<TextView>(R.id.txt_day_light).text = dash
        requireView().findViewById<TextView>(R.id.txt_day_rem).text = dash
        requireView().findViewById<TextView>(R.id.txt_day_awake).text = dash
        requireView().findViewById<TextView>(R.id.txt_total_sleep_time).text = ""
        requireView().findViewById<TextView>(R.id.txt_day_nap_summary).visibility = View.GONE

        // Clear health metric cards
        clearHealthMetrics()

        val localDateStr = dateFmt.format(calendar.time)
        val (utcStart, utcEnd) = sleepDateToUtcQueryRange(localDateStr)

        chartJob = viewLifecycleOwner.lifecycleScope.launch {
            if (!isAdded) return@launch

            // Fetch sleep records with UTC date range, then filter by local sleep-date attribution
            val allRecords = try {
                CachedHealthRepository.getSleepRecordsForDateRange(utcStart, utcEnd)
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { Log.e("TrendsFragment", "getSleepRecords(day) failed", e); emptyList() }

            val sleepRecords = allRecords.filter { rec ->
                val startMs = parseSleepTimestamp(rec)
                startMs != null && computeSleepDate(startMs) == localDateStr
            }
            Log.d("TrendsFragment", "Day view: $localDateStr → UTC $utcStart..$utcEnd, ${allRecords.size} raw → ${sleepRecords.size} for this night")

            // Sleep score — derive UTC date from session for lookup
            try {
                val scoreUtcDate = sleepRecords.firstNotNullOfOrNull {
                    (it["startDate"] as? String) ?: (it["startTime"] as? String)?.take(10)
                } ?: utcStart
                val result = try {
                    CachedHealthRepository.getSleepScore(scoreUtcDate)
                } catch (e: CancellationException) { throw e
                } catch (e: Exception) { Log.e("TrendsFragment", "getSleepScore failed", e); null }
                if (isAdded && result != null && result.first > 0) {
                    scoreRingView.score = result.first
                    val pct = scoreToPercentile(result.first)
                    bellCurveView.percentile = pct
                    txtPercentile.text = "You slept better than $pct% of people"
                }
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { Log.e("TrendsFragment", "Score UI update failed", e) }

            // Update sleep phases
            try {
                Log.d("TrendsFragment", "Day view: got ${sleepRecords.size} sleep records for $localDateStr")
                if (sleepRecords.isNotEmpty()) {
                    val first = sleepRecords.first()
                    Log.d("TrendsFragment", "First record keys: ${first.keys}, phases=${(first["phases"] as? List<*>)?.size ?: "null"}")
                }
                if (isAdded && sleepRecords.isNotEmpty()) {
                    val sessionsResult = buildSessionsFromRecords(sleepRecords)
                    val mainSession = sessionsResult.main
                    val napSessions = sessionsResult.naps

                    // Show main session in hypnogram (with awake gaps filled in)
                    val filledPhases = mutableListOf<SleepPhaseChartView.Phase>()
                    if (mainSession.isNotEmpty()) {
                        val sessionStart = mainSession.first().startTimeMs
                        for (i in mainSession.indices) {
                            val expectedStart = if (i == 0) sessionStart
                            else mainSession[i - 1].startTimeMs + mainSession[i - 1].durationMinutes * 60_000L
                            val gapMin = ((mainSession[i].startTimeMs - expectedStart) / 60_000L).toInt()
                            if (gapMin > 0) {
                                filledPhases.add(SleepPhaseChartView.Phase("awake", gapMin, expectedStart))
                            }
                            filledPhases.add(mainSession[i])
                        }
                        phaseHypnogram.setData(filledPhases, System.currentTimeMillis())
                    }

                    // Compute phase durations from main session only
                    var deepMin = 0; var lightMin = 0; var remMin = 0; var totalMin = 0
                    for (p in mainSession) {
                        when (p.type) {
                            "deep" -> deepMin += p.durationMinutes
                            "light" -> lightMin += p.durationMinutes
                            "rem" -> remMin += p.durationMinutes
                        }
                        totalMin += p.durationMinutes
                    }
                    // Mid-sleep awake = gaps between sleep phases (filled in filledPhases)
                    val awakeMin = filledPhases.filter { it.type == "awake" }.sumOf { it.durationMinutes }
                    val sleepMin = filledPhases.filter { it.type != "awake" }.sumOf { it.durationMinutes }
                    requireView().findViewById<TextView>(R.id.txt_day_deep).text = formatMinutes(deepMin)
                    requireView().findViewById<TextView>(R.id.txt_day_light).text = formatMinutes(lightMin)
                    requireView().findViewById<TextView>(R.id.txt_day_rem).text = formatMinutes(remMin)
                    requireView().findViewById<TextView>(R.id.txt_day_awake).text = formatMinutes(awakeMin)
                    requireView().findViewById<TextView>(R.id.txt_total_sleep_time).text = formatMinutes(sleepMin)

                    // Nap summary
                    val txtNap = requireView().findViewById<TextView>(R.id.txt_day_nap_summary)
                    if (napSessions.isNotEmpty()) {
                        val napTotalMin = napSessions.sumOf { sess -> sess.sumOf { it.durationMinutes } }
                        val napStart = napSessions.first().first().startTimeMs
                        val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault())
                        val napTimeStr = timeFmt.format(Date(napStart))
                        txtNap.text = "+ ${formatMinutes(napTotalMin)} nap at $napTimeStr"
                        txtNap.visibility = View.VISIBLE
                    } else {
                        txtNap.visibility = View.GONE
                    }

                    // Sleep debt for this night (use total from all records for accuracy)
                    val allTotalMin = sleepRecords.sumOf { (it["sleepDurationMinutes"] as? Number)?.toInt() ?: 0 }
                    val debtHours = (toptMinutes - allTotalMin) / 60.0
                    val sign = if (debtHours > 0) "+" else "-"
                    txtDebtValue.text = "%s%.1fh".format(sign, abs(debtHours))
                    txtDebtValue.setTextColor(
                        ContextCompat.getColor(
                            requireContext(),
                            if (debtHours > 0) R.color.semantic_danger else R.color.success_border
                        )
                    )

                    // Load health metrics from this sleep session's biometric subcollection
                    val sessionIds = sleepRecords.mapNotNull { it["_docId"] as? String }.distinct()
                    Log.d("TrendsFragment", "Sleep sessionIds for health metrics: $sessionIds")
                    if (sessionIds.isNotEmpty()) {
                        loadHealthSparklines(sessionIds)
                    }
                } else {
                    // No sleep records — nothing to show
                }
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { Log.e("TrendsFragment", "Records UI update failed", e) }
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

        chartJob = viewLifecycleOwner.lifecycleScope.launch {
            if (!isAdded) return@launch

            val (startDate, endDate, labels, visibleIndices, dateBuckets) = buildDateRange(barCount)

            // Load sleep records for the entire range
            // Convert local date range to UTC for Firestore query
            val (utcQueryStart, utcQueryEnd) = localRangeToUtcQueryRange(startDate, endDate)
            val allSleepRecords = try {
                CachedHealthRepository.getSleepRecordsForDateRange(utcQueryStart, utcQueryEnd)
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { Log.e("TrendsFragment", "getSleepRecords($utcQueryStart..$utcQueryEnd) failed", e); emptyList() }
            Log.d("TrendsFragment", "Aggregate view: local $startDate..$endDate → UTC $utcQueryStart..$utcQueryEnd, ${allSleepRecords.size} records")

            // Group records by local sleep-date into buckets
            val recordsByBucket = groupRecordsBySleepDate(allSleepRecords, dateBuckets)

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
                        val days = recs.map { dateFromRecord(it) }
                            .distinct().size.coerceAtLeast(1)
                        TrendsStackedBarChartView.BarData(labels[i], deep / days, light / days, rem / days, awake / days)
                    } else {
                        TrendsStackedBarChartView.BarData(labels[i], deep, light, rem, awake)
                    }
                }
            }
            if (!isAdded) return@launch
            phaseStackedBars.setData(bars, visibleIndices)

            // Sleep debt per bucket — render immediately (only needs sleep records)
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
            val sign = if (cumulative >= 0f) "+" else "-"
            txtDebtValue.text = "%s%.1fh".format(sign, abs(cumulative))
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

            // Load scores from cache, lazy-fill gaps via batch API
            val scoreChart = requireView().findViewById<TrendsSleepScoreChartView>(R.id.score_line_chart)
            val cachedScores = try {
                CachedHealthRepository.getCachedSleepScores(utcQueryStart, utcQueryEnd)
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { Log.e("TrendsFragment", "getCachedSleepScores failed", e); emptyMap() }

            // Build local→UTC date mapping from sleep records for score lookup
            val localToUtcDates = mutableMapOf<String, MutableSet<String>>()
            for (rec in allSleepRecords) {
                val startMs = parseSleepTimestamp(rec) ?: continue
                val localDate = computeSleepDate(startMs)
                val utcDate = (rec["startDate"] as? String)
                    ?: (rec["startTime"] as? String)?.take(10) ?: continue
                localToUtcDates.getOrPut(localDate) { mutableSetOf() }.add(utcDate)
            }

            // Build per-bucket scores using UTC dates
            val bucketScores = FloatArray(dateBuckets.size) { 0f }
            val missingDates = mutableListOf<String>()

            for ((i, bucket) in dateBuckets.withIndex()) {
                val utcDates = bucket.flatMap { localToUtcDates[it] ?: emptySet() }.distinct()
                val datesWithScores = utcDates.filter { cachedScores.containsKey(it) }
                if (datesWithScores.isNotEmpty()) {
                    bucketScores[i] = datesWithScores.map { cachedScores[it]!!.first.toFloat() }.average().toFloat()
                } else {
                    missingDates.addAll(utcDates.filter { it !in cachedScores })
                }
            }

            // Show cached scores immediately before fetching missing ones
            if (isAdded) scoreChart.setData(bucketScores, labels, visibleIndices)

            // Lazy-fill: batch-fetch missing scores (max 7 at a time)
            if (missingDates.isNotEmpty()) {
                val fetchedScores = mutableMapOf<String, Int>()
                try {
                    for (chunk in missingDates.distinct().chunked(7)) {
                        val results = CachedHealthRepository.batchSleepScore(chunk)
                        results?.forEach { (date, score, _) ->
                            if (score > 0) fetchedScores[date] = score
                        }
                    }
                } catch (e: CancellationException) { throw e
                } catch (e: Exception) { Log.e("TrendsFragment", "batchSleepScore failed", e) }

                // Re-compute bucket scores with newly fetched data
                val allScores = cachedScores.mapValues { it.value.first } + fetchedScores
                for ((i, bucket) in dateBuckets.withIndex()) {
                    val utcDates = bucket.flatMap { localToUtcDates[it] ?: emptySet() }.distinct()
                    val datesWithData = utcDates.filter { allScores.containsKey(it) && allScores[it]!! > 0 }
                    if (datesWithData.isNotEmpty()) {
                        bucketScores[i] = datesWithData.map { allScores[it]!!.toFloat() }.average().toFloat()
                    }
                }
                if (isAdded) scoreChart.setData(bucketScores, labels, visibleIndices)
            }

            if (isAdded) {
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
                // Month: calendar month (1st to last day of the month)
                c.set(Calendar.DAY_OF_MONTH, 1)
                val daysInMonth = c.getActualMaximum(Calendar.DAY_OF_MONTH)
                val buckets = (0 until daysInMonth).map { i ->
                    val d = c.clone() as Calendar
                    d.add(Calendar.DAY_OF_MONTH, i)
                    listOf(dateFmt.format(d.time))
                }
                val labels = buckets.map { b ->
                    b.first().substring(8).trimStart('0')
                }
                val last = daysInMonth - 1
                val vis = setOf(0, last / 4, last / 2, last * 3 / 4, last)
                DateRangeInfo(buckets.first().first(), buckets.last().last(), labels, vis, buckets)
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
                val localEndDate = dateFmt.format(Calendar.getInstance().time)
                val startCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, -27) }
                val localStartDate = dateFmt.format(startCal.time)
                val (utcStart, utcEnd) = localRangeToUtcQueryRange(localStartDate, localEndDate)

                val sleepRecords = CachedHealthRepository.getSleepRecordsForDateRange(utcStart, utcEnd)

                if (sleepRecords.isEmpty()) {
                    heatmap.setGrid(List(4) { FloatArray(7) { 0f } })
                    txtBedtimeVar.text = "±0 min"
                    txtWaketimeVar.text = "±0 min"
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

                txtBedtimeVar.text = "±${bedtimeVarMin} min"
                txtWaketimeVar.text = "±${waketimeVarMin} min"

                // Build 4x7 heatmap from sleep quality (sleep efficiency as 0-1)
                val grid = List(4) { FloatArray(7) { 0f } }
                val byDate = sleepRecords.groupBy { rec ->
                    val startMs = parseSleepTimestamp(rec)
                    if (startMs != null) computeSleepDate(startMs) else dateFromRecord(rec)
                }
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

            } catch (e: CancellationException) { throw e
            } catch (e: Exception) {
                Log.e("TrendsFragment", "loadConsistency failed", e)
                heatmap.setGrid(List(4) { FloatArray(7) { 0f } })
            }
        }
    }

    // ── Health sparklines ───────────────────────────────────────

    private fun clearHealthMetrics() {
        val v = view ?: return
        val dash = getString(R.string.dash_value)
        for (id in intArrayOf(R.id.txt_hr_value, R.id.txt_bp_value, R.id.txt_spo2_value, R.id.txt_stress_value)) {
            v.findViewById<TextView>(id)?.text = dash
        }
        for (id in intArrayOf(R.id.txt_hr_trend, R.id.txt_bp_trend, R.id.txt_spo2_trend, R.id.txt_stress_trend)) {
            v.findViewById<TextView>(id)?.text = ""
        }
        for (id in intArrayOf(R.id.spark_hr, R.id.spark_bp, R.id.spark_spo2, R.id.spark_stress)) {
            v.findViewById<MiniSparklineView>(id)?.setData(floatArrayOf(), 0)
        }
    }

    private fun parseSleepTimestamp(rec: Map<String, Any?>): Long? {
        val iso = rec["startTime"] as? String ?: return null
        return try { isoFmt.parse(iso)?.time } catch (_: Exception) { null }
    }

    private fun parseCollectionTimestamp(rec: Map<String, Any?>): Long? {
        val iso = rec["collectionTime"] as? String ?: return null
        return try { isoFmt.parse(iso)?.time } catch (_: Exception) { null }
    }

    /**
     * Load health metrics from the biometric subcollections of the given sleep sessions.
     * Each session's biometrics are at: users/{uid}/sleepSessions/{sid}/biometrics/
     * No timestamp filtering needed — every doc under that path belongs to the session.
     */
    private fun loadHealthSparklines(sessionIds: List<String>) {
        viewLifecycleOwner.lifecycleScope.launch {
            if (!isAdded) return@launch
            val view = requireView()

            // Fetch all biometrics from all session subcollections
            val allBiometrics = mutableListOf<Map<String, Any?>>()
            for (sid in sessionIds) {
                try {
                    allBiometrics += FirestoreHealthRepository.getBiometricsForSleepSession(sid)
                } catch (e: CancellationException) { throw e
                } catch (e: Exception) { Log.e("TrendsFragment", "getBiometricsForSession($sid) failed", e) }
            }
            Log.d("TrendsFragment", "Session biometrics: ${allBiometrics.size} records from ${sessionIds.size} sessions")

            val sorted = allBiometrics.sortedBy { parseCollectionTimestamp(it) ?: 0L }

            val red = 0xFFE04848.toInt()
            val teal = 0xFF38B0A8.toInt()
            val yellow = 0xFFF8C860.toInt()

            // Heart Rate
            renderSparkline(view, sorted, "HEART_RATE",
                R.id.spark_hr, R.id.txt_hr_value, R.id.txt_hr_trend, red,
                { (it["heartRate"] as? Number)?.toFloat() }, { v -> "${v.toInt()} bpm" })

            // Blood Pressure
            renderBpSparkline(view, sorted)

            // SpO2
            renderSparkline(view, sorted, "BLOOD_OXYGEN",
                R.id.spark_spo2, R.id.txt_spo2_value, R.id.txt_spo2_trend, teal,
                { (it["spo2"] as? Number)?.toFloat() }, { v -> "${v.toInt()}%" })

            // Stress (from HRV)
            renderStressSparkline(view, sorted, yellow)
        }
    }

    private fun renderSparkline(
        view: View,
        allRecords: List<Map<String, Any?>>,
        metricType: String,
        sparkId: Int,
        valueId: Int,
        trendId: Int,
        color: Int,
        extractValue: (Map<String, Any?>) -> Float?,
        formatValue: (Float) -> String
    ) {
        val values = allRecords
            .filter { (it["metricType"] as? String) == metricType }
            .mapNotNull { extractValue(it) }
        Log.d("TrendsFragment", "renderSparkline($metricType): ${values.size} values")
        if (values.isNotEmpty()) {
            view.findViewById<MiniSparklineView>(sparkId).setData(values.toFloatArray(), color)
            val avg = values.average().toFloat()
            view.findViewById<TextView>(valueId).text = formatValue(avg)
            val min = values.min()
            val max = values.max()
            view.findViewById<TextView>(trendId).text = "${formatValue(min)} – ${formatValue(max)}"
        }
    }

    private fun renderBpSparkline(view: View, allRecords: List<Map<String, Any?>>) {
        val red = 0xFFE04848.toInt()
        val bpRecords = allRecords.filter { (it["metricType"] as? String) == "BLOOD_PRESSURE" }
        val systolics = bpRecords.mapNotNull { (it["systolic"] as? Number)?.toFloat() }
        val diastolics = bpRecords.mapNotNull { (it["diastolic"] as? Number)?.toFloat() }
        if (systolics.isNotEmpty()) {
            view.findViewById<MiniSparklineView>(R.id.spark_bp).setData(systolics.toFloatArray(), red)
            val avgSys = systolics.average().toInt()
            val avgDia = if (diastolics.isNotEmpty()) diastolics.average().toInt() else 0
            view.findViewById<TextView>(R.id.txt_bp_value).text = "$avgSys/$avgDia"
            view.findViewById<TextView>(R.id.txt_bp_trend).text =
                "${systolics.min().toInt()} – ${systolics.max().toInt()} mmHg"
        }
    }

    private fun renderStressSparkline(view: View, allRecords: List<Map<String, Any?>>, color: Int) {
        val hrvValues = allRecords
            .filter { (it["metricType"] as? String) == "HRV" }
            .mapNotNull { (it["hrv"] as? Number)?.toFloat() }
        if (hrvValues.isNotEmpty()) {
            view.findViewById<MiniSparklineView>(R.id.spark_stress).setData(hrvValues.toFloatArray(), color)
            val avgHrv = hrvValues.average().toFloat()
            val label = when {
                avgHrv < 30f -> "High"
                avgHrv < 50f -> "Medium"
                else -> "Low"
            }
            view.findViewById<TextView>(R.id.txt_stress_value).text = label
            view.findViewById<TextView>(R.id.txt_stress_trend).text =
                "HRV ${hrvValues.min().toInt()} – ${hrvValues.max().toInt()} ms"
        }
    }

    // ── Helpers ──────────────────────────────────────────────────

    private data class SessionsResult(
        val main: List<SleepPhaseChartView.Phase>,
        val naps: List<List<SleepPhaseChartView.Phase>>
    )

    /**
     * Parse sleep phases from records, split into sessions (gap > 60 min),
     * and return the main (longest) session + nap sessions — same logic as HomeFragment.
     */
    private fun buildSessionsFromRecords(records: List<Map<String, Any?>>): SessionsResult {
        val allPhases = mutableListOf<SleepPhaseChartView.Phase>()
        for (rec in records.reversed()) {
            val rawPhases = (rec["phases"] ?: rec["sleepPhases"]) as? List<*> ?: continue
            rawPhases.mapNotNull { item ->
                val m = item as? Map<*, *> ?: return@mapNotNull null
                val type = (m["sleepTypeLabel"] ?: m["type"]) as? String ?: return@mapNotNull null
                val dur = (m["durationSeconds"] as? Number)?.let { it.toInt() / 60 }
                    ?: (m["durationMinutes"] as? Number)?.toInt()
                    ?: 0
                val tsMs: Long = when (val raw = m["startTimestamp"]) {
                    is Number -> raw.toLong()
                    is String -> try { isoFmt.parse(raw)?.time ?: 0L } catch (_: Exception) { 0L }
                    else -> 0L
                }
                if (dur > 0) SleepPhaseChartView.Phase(type, dur, tsMs) else null
            }.let { allPhases.addAll(it) }
        }

        val nowMs = System.currentTimeMillis()

        // Get timestamped, non-awake phases sorted chronologically
        var sleepPhases = allPhases.filter { it.startTimeMs > 0 && it.type != "awake" }
            .sortedBy { it.startTimeMs }

        if (sleepPhases.isEmpty() && allPhases.isNotEmpty()) {
            // Fallback: build synthetic timestamps from record startTime
            val startStr = records.mapNotNull { it["startTime"] as? String }.minOrNull()
            val baseMs = if (startStr != null) {
                try { isoFmt.parse(startStr)?.time ?: nowMs } catch (_: Exception) { nowMs }
            } else nowMs
            var cursor = baseMs
            sleepPhases = allPhases.filter { it.type != "awake" }.map { p ->
                val ph = SleepPhaseChartView.Phase(p.type, p.durationMinutes, cursor)
                cursor += p.durationMinutes * 60_000L
                ph
            }
        }

        if (sleepPhases.isEmpty()) return SessionsResult(emptyList(), emptyList())

        // Split into sessions (gap > 60 min = new session)
        val sessionGapMs = 60 * 60_000L
        val sessions = mutableListOf<MutableList<SleepPhaseChartView.Phase>>()
        var currentSession = mutableListOf(sleepPhases.first())
        for (i in 1 until sleepPhases.size) {
            val prevEnd = sleepPhases[i - 1].startTimeMs +
                sleepPhases[i - 1].durationMinutes * 60_000L
            if (sleepPhases[i].startTimeMs - prevEnd > sessionGapMs) {
                sessions.add(currentSession)
                currentSession = mutableListOf()
            }
            currentSession.add(sleepPhases[i])
        }
        sessions.add(currentSession)

        val mainSession = sessions.maxByOrNull { session ->
            session.sumOf { it.durationMinutes }
        } ?: sessions.first()

        val napSessions = sessions.filter { it !== mainSession }

        return SessionsResult(mainSession, napSessions)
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

    /**
     * Compute the local "sleep date" for a sleep session start time.
     * Rule: sleep starting between 8pm on day D and 6am on day D+1 (device local time)
     * is attributed to day D.
     * - Local hour 0-5 (midnight–6am): sleep date = previous day
     * - Local hour 6-23: sleep date = current day
     */
    private fun computeSleepDate(startTimeMs: Long): String {
        val local = Calendar.getInstance().apply { timeInMillis = startTimeMs }
        if (local.get(Calendar.HOUR_OF_DAY) < 6) {
            local.add(Calendar.DAY_OF_MONTH, -1)
        }
        return dateFmt.format(local.time)
    }

    /**
     * Given a local sleep date D, return the UTC date range that covers the
     * 8pm D to 6am D+1 (local time) sleep window for Firestore queries.
     */
    private fun sleepDateToUtcQueryRange(localDateStr: String): Pair<String, String> {
        val localCal = Calendar.getInstance().apply {
            time = dateFmt.parse(localDateStr)!!
            set(Calendar.HOUR_OF_DAY, 20)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val utcStartDate = utcDateFmt.format(localCal.time)
        localCal.add(Calendar.HOUR_OF_DAY, 10) // 8pm + 10h = 6am next day
        val utcEndDate = utcDateFmt.format(localCal.time)
        return utcStartDate to utcEndDate
    }

    /**
     * Expand a local date range to cover all possible UTC dates for sleep sessions
     * starting between 8pm on the first date and 6am after the last date.
     */
    private fun localRangeToUtcQueryRange(localStart: String, localEnd: String): Pair<String, String> {
        val startCal = Calendar.getInstance().apply {
            time = dateFmt.parse(localStart)!!
            set(Calendar.HOUR_OF_DAY, 20)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val endCal = Calendar.getInstance().apply {
            time = dateFmt.parse(localEnd)!!
            add(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 6)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return utcDateFmt.format(startCal.time) to utcDateFmt.format(endCal.time)
    }

    /**
     * Group sleep records into date bucket indices using local sleep-date attribution.
     */
    private fun groupRecordsBySleepDate(
        records: List<Map<String, Any?>>,
        dateBuckets: List<List<String>>
    ): Map<Int, List<Map<String, Any?>>> {
        val dateToIndex = mutableMapOf<String, Int>()
        for ((i, bucket) in dateBuckets.withIndex()) {
            for (d in bucket) dateToIndex[d] = i
        }
        return records
            .groupBy { rec ->
                val startMs = parseSleepTimestamp(rec)
                val sleepDate = if (startMs != null) computeSleepDate(startMs) else dateFromRecord(rec)
                dateToIndex[sleepDate] ?: -1
            }
            .filterKeys { it >= 0 }
    }

    /** Extract YYYY-MM-DD date from a record (handles both sleep sessions and biometric/activity docs). */
    private fun dateFromRecord(rec: Map<String, Any?>): String =
        (rec["collectionDate"] as? String)
            ?: (rec["startDate"] as? String)
            ?: (rec["collectionTime"] as? String)?.take(10)
            ?: (rec["startTime"] as? String)?.take(10) ?: ""
}

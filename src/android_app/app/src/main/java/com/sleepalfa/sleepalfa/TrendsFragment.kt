package com.sleepalfa.sleepalfa

import android.os.Bundle
import android.text.Html
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class TrendsFragment : Fragment(R.layout.fragment_trends) {

    private enum class Period { DAY, WEEK, MONTH, YEAR }

    private var currentPeriod: Period = Period.DAY
    private val calendar: Calendar = Calendar.getInstance()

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

        populateConsistency(view)
        populateHealthSparklines(view)

        switchPeriod(Period.DAY)
    }

    private fun switchPeriod(p: Period) {
        currentPeriod = p
        // Reset calendar to today when switching periods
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
        // Block navigation into the future
        if (tentative.after(Calendar.getInstance())) return
        calendar.timeInMillis = tentative.timeInMillis
        updateDateLabel()
        updateDateNavVisibility()
        updateChartsForPeriod()
    }

    /** Hide or dim the forward arrow when already at the current period. */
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

    private fun showDayView() {
        sectionDayScore.visibility = View.VISIBLE
        phaseHypnogram.visibility = View.VISIBLE
        phaseStackedBars.visibility = View.GONE
        cardScoreChart.visibility = View.GONE
        debtBarChart.visibility = View.GONE
        dayPhaseDurations.visibility = View.VISIBLE
        aggregateLegend.visibility = View.GONE

        // Score ring
        scoreRingView.score = 82
        bellCurveView.percentile = 74

        val now = System.currentTimeMillis()
        val base = now - 8 * 3600_000L
        phaseHypnogram.setPhaseData(buildDummyHypnogram(base))

        txtDebtValue.text = "3.5h"
        txtDebtValue.setTextColor(
            ContextCompat.getColor(requireContext(), R.color.semantic_danger)
        )
        requireView().findViewById<TextView>(R.id.txt_debt_subtitle).text =
            getString(R.string.trends_debt_based_on_goal)
    }

    private fun showAggregateView(barCount: Int) {
        sectionDayScore.visibility = View.GONE
        phaseHypnogram.visibility = View.GONE
        phaseStackedBars.visibility = View.VISIBLE
        cardScoreChart.visibility = View.VISIBLE
        debtBarChart.visibility = View.VISIBLE
        dayPhaseDurations.visibility = View.GONE
        aggregateLegend.visibility = View.VISIBLE

        val labels = makeBarLabels(barCount)
        val visibleLabelIndices: Set<Int>? = when (barCount) {
            30 -> setOf(0, 6, 13, 20, 29)
            else -> null
        }

        phaseStackedBars.setData(buildDummyStackedBars(barCount, labels), visibleLabelIndices)

        val scoreChart =
            requireView().findViewById<TrendsSleepScoreChartView>(R.id.score_line_chart)
        val scores = buildDummyScores(barCount)
        scoreChart.setData(scores, labels, visibleLabelIndices)
        val avg = scores.average().toInt()
        val best = scores.max().toInt()
        val worst = scores.min().toInt()
        txtScoreSummary.text = Html.fromHtml(
            getString(R.string.trends_avg_best_worst, avg, best, worst),
            Html.FROM_HTML_MODE_LEGACY
        )

        val debts = buildDummyDebt(barCount)
        debtBarChart.setData(debts, labels, visibleLabelIndices)
        val cumulative = debts.sum()
        txtDebtValue.text = "%.1fh".format(kotlin.math.abs(cumulative))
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

    // ── Dummy data generators ──

    private fun buildDummyHypnogram(base: Long): List<SleepPhaseChartView.Phase> {
        var t = base
        val phases = mutableListOf<SleepPhaseChartView.Phase>()
        fun add(type: String, min: Int) {
            phases.add(SleepPhaseChartView.Phase(type, min, t))
            t += min * 60_000L
        }
        add("light", 15); add("deep", 40); add("light", 25); add("rem", 20)
        add("light", 35); add("deep", 30); add("light", 40); add("rem", 18)
        add("awake", 5); add("light", 30); add("rem", 20); add("light", 25)
        add("deep", 16); add("rem", 8); add("awake", 3); add("light", 25)
        return phases
    }

    private fun buildDummyStackedBars(
        count: Int,
        labels: List<String>
    ): List<TrendsStackedBarChartView.BarData> {
        val rng = java.util.Random(42L + count.toLong())
        return List(count) { i ->
            val total = 380 + rng.nextInt(140)
            val deep = (total * (0.18f + rng.nextFloat() * 0.08f)).toInt()
            val rem = (total * (0.18f + rng.nextFloat() * 0.08f)).toInt()
            val awake = (total * (0.03f + rng.nextFloat() * 0.04f)).toInt()
            val light = (total - deep - rem - awake).coerceAtLeast(0)
            TrendsStackedBarChartView.BarData(labels[i], deep, light, rem, awake)
        }
    }

    private fun buildDummyScores(count: Int): FloatArray {
        val rng = java.util.Random(99L + count.toLong())
        return FloatArray(count) { 60f + rng.nextFloat() * 35f }
    }

    private fun buildDummyDebt(count: Int): FloatArray {
        val rng = java.util.Random(7L + count.toLong())
        return FloatArray(count) { (rng.nextFloat() - 0.35f) * 2.5f }
    }

    private fun makeBarLabels(count: Int): List<String> = when (count) {
        7 -> listOf("M", "T", "W", "T", "F", "S", "S")
        30 -> (1..30).map { it.toString() }
        12 -> listOf("J", "F", "M", "A", "M", "J", "J", "A", "S", "O", "N", "D")
        else -> List(count) { (it + 1).toString() }
    }

    private fun populateConsistency(view: View) {
        val heatmap = view.findViewById<TrendsConsistencyHeatmapView>(R.id.consistency_heatmap)
        val rng = java.util.Random(1234L)
        val grid = List(4) { FloatArray(7) { 0.35f + rng.nextFloat() * 0.65f } }
        heatmap.setGrid(grid)

        txtBedtimeVar.text = Html.fromHtml(
            getString(R.string.trends_bedtime_variance, 35), Html.FROM_HTML_MODE_LEGACY
        )
        txtWaketimeVar.text = Html.fromHtml(
            getString(R.string.trends_waketime_variance, 22), Html.FROM_HTML_MODE_LEGACY
        )
    }

    private fun populateHealthSparklines(view: View) {
        val red = 0xFFE04848.toInt()
        val teal = 0xFF38B0A8.toInt()
        val purple = 0xFF9A8CF0.toInt()
        val yellow = 0xFFF8C860.toInt()
        val orange = 0xFFF08848.toInt()

        view.findViewById<MiniSparklineView>(R.id.spark_hr)
            .setData(floatArrayOf(72f, 70f, 74f, 68f, 69f, 67f, 68f), red)
        view.findViewById<MiniSparklineView>(R.id.spark_bp)
            .setData(floatArrayOf(118f, 122f, 119f, 124f, 117f, 120f, 120f), red)
        view.findViewById<MiniSparklineView>(R.id.spark_spo2)
            .setData(floatArrayOf(95f, 96f, 97f, 96f, 98f, 97f, 97f), teal)
        view.findViewById<MiniSparklineView>(R.id.spark_stress)
            .setData(floatArrayOf(70f, 65f, 60f, 55f, 52f, 48f, 45f), yellow)
        view.findViewById<MiniSparklineView>(R.id.spark_steps)
            .setData(floatArrayOf(6200f, 7100f, 6800f, 7500f, 7200f, 8000f, 8245f), purple)
        view.findViewById<MiniSparklineView>(R.id.spark_temp)
            .setData(floatArrayOf(36.6f, 36.7f, 36.9f, 36.7f, 36.8f, 36.7f, 36.8f), orange)
    }
}

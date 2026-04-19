package com.sleepalfa.sleepalfa.sleepinsights

import android.os.Bundle
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.sleepalfa.sleepalfa.R

class SleepInsightsFragment : Fragment(R.layout.fragment_sleep_insights) {

    private val viewModel: SleepInsightViewModel by viewModels()
    private lateinit var adapter: SleepInsightAdapter
    private lateinit var filterChips: List<TextView>
    private var selectedFilter = InsightFilter.ALL
    private var allInsights: List<SleepInsight> = emptyList()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val recyclerView = view.findViewById<RecyclerView>(R.id.rvInsights)
        val progressBar = view.findViewById<ProgressBar>(R.id.progressBar)
        val emptyState = view.findViewById<View>(R.id.llEmptyState)
        val summaryTitle = view.findViewById<TextView>(R.id.tvSummaryTitle)
        val summarySubtitle = view.findViewById<TextView>(R.id.tvSummarySubtitle)
        val emptyTitle = view.findViewById<TextView>(R.id.tvEmptyTitle)
        val emptySubtitle = view.findViewById<TextView>(R.id.tvEmptySubtitle)
        val chipAlerts = view.findViewById<TextView>(R.id.chip_alerts)
        val chipImprove = view.findViewById<TextView>(R.id.chip_improve)
        val chipOnTrack = view.findViewById<TextView>(R.id.chip_on_track)

        adapter = SleepInsightAdapter()
        recyclerView.layoutManager = LinearLayoutManager(requireContext())
        recyclerView.adapter = adapter
        recyclerView.itemAnimator = null

        setupFilters(view) {
            renderInsights(
                recyclerView = recyclerView,
                emptyState = emptyState,
                emptyTitle = emptyTitle,
                emptySubtitle = emptySubtitle,
                summaryTitle = summaryTitle,
                summarySubtitle = summarySubtitle
            )
        }

        viewModel.isLoading.observe(viewLifecycleOwner) { loading ->
            progressBar.visibility = if (loading) View.VISIBLE else View.GONE
        }

        viewModel.hasData.observe(viewLifecycleOwner) { hasData ->
            if (!hasData && viewModel.loadError.value != true) {
                summaryTitle.text = "No sleep insights yet"
                summarySubtitle.text = "Sync your ring and complete a few nights of sleep tracking to unlock personalized insight cards."
                emptyTitle.text = "No insights available"
                emptySubtitle.text = "Sync your sleep device to generate insight cards from your latest sleep data."
                emptyState.visibility = View.VISIBLE
                recyclerView.visibility = View.GONE
            }
        }

        viewModel.loadError.observe(viewLifecycleOwner) { hasError ->
            if (hasError) {
                summaryTitle.text = "Sleep Insights unavailable"
                summarySubtitle.text = "We found sleep data, but the insights service could not be reached right now."
                emptyTitle.text = "Unable to load insights"
                emptySubtitle.text = "This usually means a network, authentication, or backend issue rather than no insights being detected."
                emptyState.visibility = View.VISIBLE
                recyclerView.visibility = View.GONE
            }
        }

        viewModel.insights.observe(viewLifecycleOwner) { insights ->
            allInsights = insights

            val urgentCount = insights.count { it.severity == SleepInsight.Severity.URGENT }
            val attentionCount = insights.count { it.severity == SleepInsight.Severity.ATTENTION }
            val wellCount = insights.count { it.severity == SleepInsight.Severity.WELL }

            chipAlerts.text = if (urgentCount > 0) "Alerts ($urgentCount)" else "Alerts"
            chipImprove.text = if (attentionCount > 0) "Improve ($attentionCount)" else "Improve"
            chipOnTrack.text = if (wellCount > 0) "On Track ($wellCount)" else "On Track"

            renderInsights(
                recyclerView = recyclerView,
                emptyState = emptyState,
                emptyTitle = emptyTitle,
                emptySubtitle = emptySubtitle,
                summaryTitle = summaryTitle,
                summarySubtitle = summarySubtitle
            )
        }

        viewModel.loadInsights()
    }

    private fun setupFilters(view: View, onChanged: () -> Unit) {
        val chipAll = view.findViewById<TextView>(R.id.chip_all)
        val chipAlerts = view.findViewById<TextView>(R.id.chip_alerts)
        val chipImprove = view.findViewById<TextView>(R.id.chip_improve)
        val chipOnTrack = view.findViewById<TextView>(R.id.chip_on_track)

        filterChips = listOf(chipAll, chipAlerts, chipImprove, chipOnTrack)

        chipAll.setOnClickListener {
            selectedFilter = InsightFilter.ALL
            selectChip(chipAll)
            onChanged()
        }
        chipAlerts.setOnClickListener {
            selectedFilter = InsightFilter.ALERTS
            selectChip(chipAlerts)
            onChanged()
        }
        chipImprove.setOnClickListener {
            selectedFilter = InsightFilter.IMPROVE
            selectChip(chipImprove)
            onChanged()
        }
        chipOnTrack.setOnClickListener {
            selectedFilter = InsightFilter.ON_TRACK
            selectChip(chipOnTrack)
            onChanged()
        }

        selectChip(chipAll)
    }

    private fun selectChip(selected: TextView) {
        val ctx = requireContext()
        for (chip in filterChips) {
            val isSelected = chip == selected
            if (isSelected) {
                val bgRes = when (chip.id) {
                    R.id.chip_alerts -> R.drawable.bg_chip_red
                    R.id.chip_improve -> R.drawable.bg_chip_yellow
                    R.id.chip_on_track -> R.drawable.bg_chip_green
                    else -> R.drawable.bg_chip_selected
                }
                chip.setBackgroundResource(bgRes)
                chip.setTextColor(ContextCompat.getColor(ctx, R.color.white))
                chip.typeface = resources.getFont(R.font.inter_semibold)
            } else {
                val inactiveBgRes = when (chip.id) {
                    R.id.chip_alerts -> R.drawable.bg_chip_red_inactive
                    R.id.chip_improve -> R.drawable.bg_chip_yellow_inactive
                    R.id.chip_on_track -> R.drawable.bg_chip_green_inactive
                    else -> R.drawable.bg_chip_unselected
                }
                val inactiveTextRes = when (chip.id) {
                    R.id.chip_alerts -> R.color.insight_urgent
                    R.id.chip_improve -> R.color.insight_attention
                    R.id.chip_on_track -> R.color.insight_well
                    else -> R.color.text_secondary
                }
                chip.setBackgroundResource(inactiveBgRes)
                chip.setTextColor(ContextCompat.getColor(ctx, inactiveTextRes))
                chip.typeface = resources.getFont(R.font.inter_regular)
            }
        }
    }

    private fun renderInsights(
        recyclerView: RecyclerView,
        emptyState: View,
        emptyTitle: TextView,
        emptySubtitle: TextView,
        summaryTitle: TextView,
        summarySubtitle: TextView
    ) {
        if (viewModel.loadError.value == true) {
            emptyState.visibility = View.VISIBLE
            recyclerView.visibility = View.GONE
            return
        }

        if (viewModel.hasData.value != true) return

        val filteredInsights = when (selectedFilter) {
            InsightFilter.ALL -> allInsights
            InsightFilter.ALERTS -> allInsights.filter { it.severity == SleepInsight.Severity.URGENT }
            InsightFilter.IMPROVE -> allInsights.filter { it.severity == SleepInsight.Severity.ATTENTION }
            InsightFilter.ON_TRACK -> allInsights.filter { it.severity == SleepInsight.Severity.WELL }
        }

        val listItems = buildGroupedList(filteredInsights, selectedFilter == InsightFilter.ALL)
        adapter.submitList(listItems)

        if (allInsights.isEmpty()) {
            summaryTitle.text = "Nothing concerning detected"
            summarySubtitle.text = "We analyzed your latest night and seven-day history, but no insight card crossed a detection threshold."
            emptyTitle.text = "No insights matched"
            emptySubtitle.text = "No cards were generated from the latest sleep analysis."
            emptyState.visibility = View.VISIBLE
            recyclerView.visibility = View.GONE
            return
        }

        summaryTitle.text = "Sleep Insights"
        summarySubtitle.text = "Generated from your most recent sleep session and recent trends."

        if (filteredInsights.isEmpty()) {
            emptyTitle.text = when (selectedFilter) {
                InsightFilter.ALL -> "No insights matched"
                InsightFilter.ALERTS -> "No urgent insights"
                InsightFilter.IMPROVE -> "Nothing to improve"
                InsightFilter.ON_TRACK -> "Nothing on track yet"
            }
            emptySubtitle.text = when (selectedFilter) {
                InsightFilter.ALL -> "No cards matched the current selection."
                InsightFilter.ALERTS -> "Your latest analysis did not produce any urgent alert cards."
                InsightFilter.IMPROVE -> "Your latest analysis did not produce any attention-level cards."
                InsightFilter.ON_TRACK -> "Your latest analysis did not produce any well-status cards."
            }
            emptyState.visibility = View.VISIBLE
            recyclerView.visibility = View.GONE
        } else {
            emptyState.visibility = View.GONE
            recyclerView.visibility = View.VISIBLE
        }
    }

    private fun buildGroupedList(
        insights: List<SleepInsight>,
        showHeaders: Boolean
    ): List<InsightListItem> {
        if (!showHeaders) return insights.map { InsightListItem.Card(it) }

        val items = mutableListOf<InsightListItem>()
        val groups = listOf(
            Triple("ALERTS", SleepInsight.Severity.URGENT, insights.filter { it.severity == SleepInsight.Severity.URGENT }),
            Triple("IMPROVEMENTS", SleepInsight.Severity.ATTENTION, insights.filter { it.severity == SleepInsight.Severity.ATTENTION }),
            Triple("ON TRACK", SleepInsight.Severity.WELL, insights.filter { it.severity == SleepInsight.Severity.WELL })
        )
        for ((label, severity, group) in groups) {
            if (group.isNotEmpty()) {
                items.add(InsightListItem.Header(label, group.size, severity))
                group.forEach { items.add(InsightListItem.Card(it)) }
            }
        }
        return items
    }

    private enum class InsightFilter {
        ALL,
        ALERTS,
        IMPROVE,
        ON_TRACK
    }
}

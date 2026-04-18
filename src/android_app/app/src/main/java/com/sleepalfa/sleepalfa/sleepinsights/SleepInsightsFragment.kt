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
import com.google.android.material.chip.Chip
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
        val summaryUrgent = view.findViewById<Chip>(R.id.tvSummaryUrgent)
        val summaryAttention = view.findViewById<Chip>(R.id.tvSummaryAttention)
        val summaryWell = view.findViewById<Chip>(R.id.tvSummaryWell)
        val summaryTitle = view.findViewById<TextView>(R.id.tvSummaryTitle)
        val summarySubtitle = view.findViewById<TextView>(R.id.tvSummarySubtitle)
        val emptyTitle = view.findViewById<TextView>(R.id.tvEmptyTitle)
        val emptySubtitle = view.findViewById<TextView>(R.id.tvEmptySubtitle)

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

            bindChip(summaryUrgent, urgentCount, "Urgent", R.color.insight_urgent)
            bindChip(summaryAttention, attentionCount, "Attention", R.color.insight_attention)
            bindChip(summaryWell, wellCount, "Well", R.color.insight_well)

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
    }

    private fun selectChip(selected: TextView) {
        val ctx = requireContext()
        for (chip in filterChips) {
            val isSelected = chip == selected
            chip.setBackgroundResource(if (isSelected) R.drawable.bg_chip_selected else R.drawable.bg_chip_unselected)
            chip.setTextColor(ContextCompat.getColor(ctx, if (isSelected) R.color.white else R.color.text_secondary))
            chip.typeface = resources.getFont(if (isSelected) R.font.inter_semibold else R.font.inter_regular)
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

        adapter.submitList(filteredInsights)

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

    private fun bindChip(chip: Chip, count: Int, label: String, colorRes: Int) {
        chip.visibility = if (count > 0) View.VISIBLE else View.GONE
        if (count == 0) return
        chip.text = "$count $label"
        chip.setTextColor(ContextCompat.getColor(requireContext(), colorRes))
    }

    private enum class InsightFilter {
        ALL,
        ALERTS,
        IMPROVE,
        ON_TRACK
    }
}

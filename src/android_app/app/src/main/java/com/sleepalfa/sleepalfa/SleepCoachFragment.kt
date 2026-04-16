package com.sleepalfa.sleepalfa

import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment

class SleepCoachFragment : Fragment(R.layout.fragment_sleep_coach) {

    private lateinit var chips: List<TextView>
    private lateinit var sections: List<View>

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupExpandableCard(view, R.id.header_insight_bedtime, R.id.body_insight_bedtime, R.id.ic_expand_bedtime)
        setupExpandableCard(view, R.id.header_insight_screen, R.id.body_insight_screen, R.id.ic_expand_screen)
        setupExpandableCard(view, R.id.header_insight_hydration, R.id.body_insight_hydration, R.id.ic_expand_hydration)
        setupExpandableCard(view, R.id.header_insight_exercise, R.id.body_insight_exercise, R.id.ic_expand_exercise)
        setupExpandableCard(view, R.id.header_insight_deep, R.id.body_insight_deep, R.id.ic_expand_deep)
        setupExpandableCard(view, R.id.header_insight_consistency, R.id.body_insight_consistency, R.id.ic_expand_consistency)

        setupFilters(view)
    }

    private fun setupFilters(view: View) {
        val chipAll = view.findViewById<TextView>(R.id.chip_all)
        val chipAlerts = view.findViewById<TextView>(R.id.chip_alerts)
        val chipImprove = view.findViewById<TextView>(R.id.chip_improve)
        val chipOnTrack = view.findViewById<TextView>(R.id.chip_on_track)

        val sectionAlerts = view.findViewById<View>(R.id.section_alerts)
        val sectionImprove = view.findViewById<View>(R.id.section_improve)
        val sectionOnTrack = view.findViewById<View>(R.id.section_on_track)

        chips = listOf(chipAll, chipAlerts, chipImprove, chipOnTrack)
        sections = listOf(sectionAlerts, sectionImprove, sectionOnTrack)

        chipAll.setOnClickListener { selectChip(chipAll); sections.forEach { it.visibility = View.VISIBLE } }
        chipAlerts.setOnClickListener { selectChip(chipAlerts); showOnly(sectionAlerts) }
        chipImprove.setOnClickListener { selectChip(chipImprove); showOnly(sectionImprove) }
        chipOnTrack.setOnClickListener { selectChip(chipOnTrack); showOnly(sectionOnTrack) }
    }

    private fun selectChip(selected: TextView) {
        val ctx = requireContext()
        for (chip in chips) {
            val isSelected = chip == selected
            chip.setBackgroundResource(if (isSelected) R.drawable.bg_chip_selected else R.drawable.bg_chip_unselected)
            chip.setTextColor(ContextCompat.getColor(ctx, if (isSelected) R.color.white else R.color.text_secondary))
            chip.typeface = resources.getFont(if (isSelected) R.font.inter_semibold else R.font.inter)
        }
    }

    private fun showOnly(target: View) {
        sections.forEach { it.visibility = if (it == target) View.VISIBLE else View.GONE }
    }

    private fun setupExpandableCard(view: View, headerId: Int, bodyId: Int, arrowId: Int) {
        val header = view.findViewById<LinearLayout>(headerId)
        val body = view.findViewById<TextView>(bodyId)
        val arrow = view.findViewById<ImageView>(arrowId)
        header.setOnClickListener {
            val isVisible = body.visibility == View.VISIBLE
            body.visibility = if (isVisible) View.GONE else View.VISIBLE
            arrow.animate().rotation(if (isVisible) 0f else 180f).setDuration(200).start()
        }
    }
}

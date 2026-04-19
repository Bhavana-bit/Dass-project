package com.sleepalfa.sleepalfa.sleepinsights

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.setPadding
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import com.sleepalfa.sleepalfa.R
import com.sleepalfa.sleepalfa.sleepinsights.SleepInsight.Disorder
import com.sleepalfa.sleepalfa.sleepinsights.SleepInsight.Severity

class SleepInsightAdapter :
    ListAdapter<InsightListItem, RecyclerView.ViewHolder>(DiffCallback()) {

    companion object {
        private const val TYPE_HEADER = 0
        private const val TYPE_CARD = 1
    }

    private val expandedTitles = mutableSetOf<String>()

    override fun getItemViewType(position: Int): Int = when (getItem(position)) {
        is InsightListItem.Header -> TYPE_HEADER
        is InsightListItem.Card -> TYPE_CARD
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_HEADER -> HeaderViewHolder(
                inflater.inflate(R.layout.item_insight_section_header, parent, false)
            )
            else -> CardViewHolder(
                inflater.inflate(R.layout.item_insight_card, parent, false)
            )
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is InsightListItem.Header -> (holder as HeaderViewHolder).bind(item)
            is InsightListItem.Card -> (holder as CardViewHolder).bind(item.insight)
        }
    }

    /* ── Section Header ── */

    inner class HeaderViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val accent: View = itemView.findViewById(R.id.viewHeaderAccent)
        private val label: TextView = itemView.findViewById(R.id.tvSectionLabel)
        private val count: TextView = itemView.findViewById(R.id.tvSectionCount)

        fun bind(header: InsightListItem.Header) {
            val ctx = itemView.context
            val colorRes = when (header.severity) {
                Severity.URGENT -> R.color.insight_urgent
                Severity.ATTENTION -> R.color.insight_attention
                Severity.WELL -> R.color.insight_well
            }
            val color = ContextCompat.getColor(ctx, colorRes)
            accent.backgroundTintList = ColorStateList.valueOf(color)
            label.text = header.label
            label.setTextColor(color)
            count.text = "(${header.count})"
        }
    }

    /* ── Insight Card (collapsible) ── */

    inner class CardViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val card = itemView as MaterialCardView
        private val severityStripe: View = itemView.findViewById(R.id.viewSeverityStripe)
        private val severityIcon: ImageView = itemView.findViewById(R.id.ivSeverityIcon)
        private val disorderBadge: TextView = itemView.findViewById(R.id.tvDisorderBadge)
        private val title: TextView = itemView.findViewById(R.id.tvInsightTitle)
        private val message: TextView = itemView.findViewById(R.id.tvInsightMessage)
        private val divider: View = itemView.findViewById(R.id.viewCardDivider)
        private val questionsHeader: TextView = itemView.findViewById(R.id.tvQuestionsHeader)
        private val questionsContainer: LinearLayout = itemView.findViewById(R.id.llQuestions)
        private val chevron: ImageView = itemView.findViewById(R.id.ivChevron)

        fun bind(insight: SleepInsight) {
            val context = itemView.context
            val palette = when (insight.severity) {
                Severity.URGENT -> SeverityPalette(
                    accent = R.color.insight_urgent,
                    icon = R.drawable.ic_warning
                )
                Severity.ATTENTION -> SeverityPalette(
                    accent = R.color.insight_attention,
                    icon = R.drawable.ic_info
                )
                Severity.WELL -> SeverityPalette(
                    accent = R.color.insight_well,
                    icon = R.drawable.ic_check_circle
                )
            }

            val accentColor = ContextCompat.getColor(context, palette.accent)
            val borderColor = ContextCompat.getColor(context, R.color.border_dark)

            card.strokeColor = borderColor
            severityStripe.backgroundTintList = ColorStateList.valueOf(accentColor)
            severityIcon.setImageResource(palette.icon)
            severityIcon.imageTintList = ColorStateList.valueOf(accentColor)

            disorderBadge.text = when (insight.disorder) {
                Disorder.APNEA -> "Apnea"
                Disorder.INSOMNIA -> "Insomnia"
            }
            disorderBadge.background = badgeBackground(
                ContextCompat.getColor(context, R.color.border_default),
                ContextCompat.getColor(context, R.color.elevation_3)
            )

            title.text = insight.title
            message.text = insight.message
            renderQuestions(insight.questions)

            // Collapse / expand — default collapsed
            val expanded = insight.title in expandedTitles
            setBodyVisibility(expanded)

            card.setOnClickListener {
                val nowExpanded = insight.title !in expandedTitles
                if (nowExpanded) expandedTitles.add(insight.title) else expandedTitles.remove(insight.title)
                setBodyVisibility(nowExpanded)
            }
        }

        private fun setBodyVisibility(expanded: Boolean) {
            val vis = if (expanded) View.VISIBLE else View.GONE
            message.visibility = vis
            divider.visibility = if (expanded && questionsHeader.visibility != View.GONE) View.VISIBLE else View.GONE
            questionsHeader.visibility = if (expanded && questionsContainer.childCount > 0) View.VISIBLE else View.GONE
            questionsContainer.visibility = if (expanded && questionsContainer.childCount > 0) View.VISIBLE else View.GONE
            chevron.rotation = if (expanded) 180f else 0f
        }

        private fun renderQuestions(questions: List<String>) {
            questionsContainer.removeAllViews()
            val context = itemView.context
            if (questions.isEmpty()) {
                questionsHeader.visibility = View.GONE
                questionsContainer.visibility = View.GONE
                return
            }

            questionsHeader.visibility = View.VISIBLE
            questionsContainer.visibility = View.VISIBLE

            val numberFill = ContextCompat.getColor(context, R.color.brand_purple)
            val textColor = ContextCompat.getColor(context, R.color.text_secondary)
            val labelTypeface = resourcesFont(R.font.poppins_semibold)
            val bodyTypeface = resourcesFont(R.font.inter_regular)

            questions.forEachIndexed { index, question ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(8), 0, 0)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }

                val numberView = TextView(context).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
                    gravity = android.view.Gravity.CENTER
                    text = "${index + 1}"
                    setTextColor(ContextCompat.getColor(context, R.color.white))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                    typeface = labelTypeface
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(numberFill)
                    }
                }

                val questionView = TextView(context).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                    ).apply {
                        marginStart = dp(10)
                    }
                    text = question
                    setTextColor(textColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    typeface = bodyTypeface
                    setLineSpacing(0f, 1.35f)
                }

                row.addView(numberView)
                row.addView(questionView)
                questionsContainer.addView(row)
            }
        }

        private fun badgeBackground(strokeColor: Int, fillColor: Int): GradientDrawable {
            return GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(999).toFloat()
                setColor(fillColor)
                setStroke(dp(1), strokeColor)
            }
        }

        private fun resourcesFont(fontRes: Int): Typeface = itemView.resources.getFont(fontRes)

        private fun dp(value: Int): Int {
            return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                value.toFloat(),
                itemView.resources.displayMetrics
            ).toInt()
        }
    }

    private data class SeverityPalette(
        val accent: Int,
        val icon: Int
    )

    private class DiffCallback : DiffUtil.ItemCallback<InsightListItem>() {
        override fun areItemsTheSame(oldItem: InsightListItem, newItem: InsightListItem): Boolean {
            return when {
                oldItem is InsightListItem.Header && newItem is InsightListItem.Header ->
                    oldItem.severity == newItem.severity
                oldItem is InsightListItem.Card && newItem is InsightListItem.Card ->
                    oldItem.insight.title == newItem.insight.title &&
                    oldItem.insight.severity == newItem.insight.severity
                else -> false
            }
        }

        override fun areContentsTheSame(oldItem: InsightListItem, newItem: InsightListItem): Boolean {
            return oldItem == newItem
        }
    }
}

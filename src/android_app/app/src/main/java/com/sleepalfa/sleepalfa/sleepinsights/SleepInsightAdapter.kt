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
    ListAdapter<SleepInsight, SleepInsightAdapter.SleepInsightViewHolder>(DiffCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SleepInsightViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_insight_card, parent, false)
        return SleepInsightViewHolder(view)
    }

    override fun onBindViewHolder(holder: SleepInsightViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class SleepInsightViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val card = itemView as MaterialCardView
        private val severityStripe: View = itemView.findViewById(R.id.viewSeverityStripe)
        private val severityIcon: ImageView = itemView.findViewById(R.id.ivSeverityIcon)
        private val severityBadge: TextView = itemView.findViewById(R.id.tvSeverityBadge)
        private val disorderBadge: TextView = itemView.findViewById(R.id.tvDisorderBadge)
        private val title: TextView = itemView.findViewById(R.id.tvInsightTitle)
        private val message: TextView = itemView.findViewById(R.id.tvInsightMessage)
        private val questionsHeader: TextView = itemView.findViewById(R.id.tvQuestionsHeader)
        private val questionsContainer: LinearLayout = itemView.findViewById(R.id.llQuestions)

        fun bind(insight: SleepInsight) {
            val context = itemView.context
            val palette = when (insight.severity) {
                Severity.URGENT -> SeverityPalette(
                    accent = R.color.insight_urgent,
                    soft = R.color.insight_urgent_bg,
                    badgeText = "URGENT",
                    icon = R.drawable.ic_warning
                )
                Severity.ATTENTION -> SeverityPalette(
                    accent = R.color.insight_attention,
                    soft = R.color.insight_attention_bg,
                    badgeText = "NEEDS ATTENTION",
                    icon = R.drawable.ic_info
                )
                Severity.WELL -> SeverityPalette(
                    accent = R.color.insight_well,
                    soft = R.color.insight_well_bg,
                    badgeText = "GOING WELL",
                    icon = R.drawable.ic_check_circle
                )
            }

            val accentColor = ContextCompat.getColor(context, palette.accent)
            val softColor = ContextCompat.getColor(context, palette.soft)
            val borderColor = ContextCompat.getColor(context, R.color.border_dark)

            card.strokeColor = borderColor
            severityStripe.backgroundTintList = ColorStateList.valueOf(accentColor)
            severityIcon.setImageResource(palette.icon)
            severityIcon.imageTintList = ColorStateList.valueOf(accentColor)

            severityBadge.text = palette.badgeText
            severityBadge.setTextColor(accentColor)
            severityBadge.background = badgeBackground(accentColor, softColor)
            severityBadge.setPadding(
                dp(10),
                dp(4),
                dp(10),
                dp(4)
            )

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
        val soft: Int,
        val badgeText: String,
        val icon: Int
    )

    private class DiffCallback : DiffUtil.ItemCallback<SleepInsight>() {
        override fun areItemsTheSame(oldItem: SleepInsight, newItem: SleepInsight): Boolean {
            return oldItem.title == newItem.title && oldItem.severity == newItem.severity
        }

        override fun areContentsTheSame(oldItem: SleepInsight, newItem: SleepInsight): Boolean {
            return oldItem == newItem
        }
    }
}

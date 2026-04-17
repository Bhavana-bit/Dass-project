package com.sleepalfa.sleepalfa

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.GridLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.firebase.auth.FirebaseAuth
import com.sleepalfa.sleepalfa.sdc.DailyScoreCalculator
import com.sleepalfa.sleepalfa.sdc.EnrollmentFormData
import com.sleepalfa.sleepalfa.sdc.FixedOpeningLineProvider
import com.sleepalfa.sleepalfa.sdc.OpeningLineProvider
import com.sleepalfa.sleepalfa.sdc.SdcRepository
import com.sleepalfa.sleepalfa.sdc.SdcRules
import com.sleepalfa.sleepalfa.sdc.SdcState
import com.sleepalfa.sleepalfa.sdc.SharedPrefsSdcRepository
import com.sleepalfa.sleepalfa.sdc.YesNoScoreCalculator

class GoalsFragment : Fragment(R.layout.fragment_goals_sdc) {

    private lateinit var repository: SdcRepository
    private val scoreCalculator: DailyScoreCalculator = YesNoScoreCalculator()
    private val openingLineProvider: OpeningLineProvider = FixedOpeningLineProvider()

    private lateinit var stateChallenge: View
    private lateinit var stateEnrollment: View
    private lateinit var stateActive: View
    private lateinit var stateComplete: View

    private lateinit var btnStartChallenge: Button
    private lateinit var tvViewRules: TextView
    private lateinit var btnBeginJourney: Button

    private lateinit var etName: EditText
    private lateinit var etPhone: EditText
    private lateinit var etEmail: EditText
    private lateinit var etCity: EditText
    private lateinit var etPrimaryGoal: EditText
    private lateinit var cbConsent: CheckBox
    private lateinit var tvConsentError: TextView
    private lateinit var tvTravelWarning: TextView

    private lateinit var spinnerSleepQuality: Spinner
    private lateinit var spinnerAvgHours: Spinner
    private lateinit var spinnerCommitment: Spinner
    private lateinit var spinnerTravelConflict: Spinner

    private lateinit var cbIssueFallAsleep: CheckBox
    private lateinit var cbIssueWakeMidnight: CheckBox
    private lateinit var cbIssueSnoring: CheckBox
    private lateinit var cbIssueTiredAfterSleep: CheckBox
    private lateinit var cbIssueDaytimeSleepiness: CheckBox
    private lateinit var cbIssueIrregularSchedule: CheckBox
    private lateinit var cbIssueStressAnxiety: CheckBox
    private lateinit var cbIssueNotSure: CheckBox

    private lateinit var tvActiveDay: TextView
    private lateinit var tvActiveScore: TextView
    private lateinit var tvActiveStreak: TextView
    private lateinit var tvActiveMotivation: TextView
    private lateinit var progressDays: ProgressBar
    private lateinit var btnDailyCheckIn: Button
    private lateinit var tvCheckinLocked: TextView
    private lateinit var gridActive: GridLayout

    private lateinit var tvCompleteIcon: TextView
    private lateinit var tvCompleteTitle: TextView
    private lateinit var tvCompleteSubtitle: TextView
    private lateinit var btnCompleteCta: Button
    private lateinit var gridComplete: GridLayout

    private val rulesLines = listOf(
        "No submission for future days",
        "No editing past day submissions",
        "One submission per calendar day only",
        "Do not start challenge if user has upcoming travel (show warning, don't block)",
        "Challenge is 21 days from enrollment date, calendar days",
        "Day index = days since enrollment start date (0-based)",
        "Score for a day = sum of 5 answers (0 or 1 each)",
        "Streak = consecutive days from most recent with score > 0"
    )

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        repository = SharedPrefsSdcRepository(requireContext())

        populateHardcodedGoals(view)
        bindViews(view)
        setupEnrollmentInputs()
        setupActions()
        renderSdc()
    }

    private fun bindViews(root: View) {
        stateChallenge = root.findViewById(R.id.sdc_state_challenge)
        stateEnrollment = root.findViewById(R.id.layout_enrollment)
        stateActive = root.findViewById(R.id.sdc_state_active)
        stateComplete = root.findViewById(R.id.sdc_state_complete)

        btnStartChallenge = root.findViewById(R.id.btn_sdc_start)
        tvViewRules = root.findViewById(R.id.tv_sdc_view_rules)
        btnBeginJourney = root.findViewById(R.id.btn_submit_enrollment)

        etName = root.findViewById(R.id.et_full_name)
        etPhone = root.findViewById(R.id.et_phone)
        etEmail = root.findViewById(R.id.et_email)
        etCity = root.findViewById(R.id.et_city)
        etPrimaryGoal = root.findViewById(R.id.et_primary_goal)
        cbConsent = root.findViewById(R.id.cb_consent)
        tvConsentError = root.findViewById(R.id.tv_consent_error)
        tvTravelWarning = root.findViewById(R.id.tv_travel_warning_enroll)

        spinnerSleepQuality = root.findViewById(R.id.spinner_sleep_quality)
        spinnerAvgHours = root.findViewById(R.id.spinner_avg_hours)
        spinnerCommitment = root.findViewById(R.id.spinner_commitment)
        spinnerTravelConflict = root.findViewById(R.id.spinner_travel_conflict)

        cbIssueFallAsleep = root.findViewById(R.id.cb_issue_fall_asleep)
        cbIssueWakeMidnight = root.findViewById(R.id.cb_issue_wake_midnight)
        cbIssueSnoring = root.findViewById(R.id.cb_issue_snoring)
        cbIssueTiredAfterSleep = root.findViewById(R.id.cb_issue_tired_after_sleep)
        cbIssueDaytimeSleepiness = root.findViewById(R.id.cb_issue_daytime_sleepiness)
        cbIssueIrregularSchedule = root.findViewById(R.id.cb_issue_irregular_schedule)
        cbIssueStressAnxiety = root.findViewById(R.id.cb_issue_stress_anxiety)
        cbIssueNotSure = root.findViewById(R.id.cb_issue_not_sure)

        tvActiveDay = root.findViewById(R.id.tv_sdc_active_day)
        tvActiveScore = root.findViewById(R.id.tv_sdc_active_score)
        tvActiveStreak = root.findViewById(R.id.tv_sdc_active_streak)
        tvActiveMotivation = root.findViewById(R.id.tv_sdc_active_motivation)
        progressDays = root.findViewById(R.id.progress_sdc_days)
        btnDailyCheckIn = root.findViewById(R.id.btn_sdc_daily_checkin)
        tvCheckinLocked = root.findViewById(R.id.tv_sdc_checkin_locked)
        gridActive = root.findViewById(R.id.grid_sdc_active)

        tvCompleteIcon = root.findViewById(R.id.tv_sdc_complete_icon)
        tvCompleteTitle = root.findViewById(R.id.tv_sdc_complete_title)
        tvCompleteSubtitle = root.findViewById(R.id.tv_sdc_complete_subtitle)
        btnCompleteCta = root.findViewById(R.id.btn_sdc_complete_cta)
        gridComplete = root.findViewById(R.id.grid_sdc_complete)
    }

    private fun setupEnrollmentInputs() {
        setSpinnerItems(spinnerSleepQuality, listOf("Excellent", "Good", "Average", "Poor", "Very Poor"))
        setSpinnerItems(spinnerAvgHours, listOf("<5 hrs", "5–6", "6–7", "7–8", ">8 hrs"))
        setSpinnerItems(spinnerCommitment, listOf("Yes", "No"))
        setSpinnerItems(
            spinnerTravelConflict,
            listOf("No, I can fully commit", "Yes but I'll manage", "Yes, may not commit fully")
        )

        spinnerTravelConflict.setSelection(0)
        spinnerTravelConflict.setOnItemSelectedListener(object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                tvTravelWarning.visibility = if (position == 2) View.VISIBLE else View.GONE
                tvTravelWarning.text = "We recommend joining the next cohort when you can fully commit."
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        })

        btnBeginJourney.isEnabled = cbConsent.isChecked
        cbConsent.setOnCheckedChangeListener { _, checked ->
            btnBeginJourney.isEnabled = checked
            if (checked) tvConsentError.visibility = View.GONE
        }
    }

    private fun setupActions() {
        btnStartChallenge.setOnClickListener {
            showEnrollment()
        }

        tvViewRules.setOnClickListener {
            showRulesBottomSheet()
        }

        btnBeginJourney.setOnClickListener {
            submitEnrollment()
        }

        btnDailyCheckIn.setOnClickListener {
            val state = repository.load(userId()) ?: return@setOnClickListener
            val dayIndex = SdcRules.dayIndexFromEnrollment(state.enrollmentDateIso)
            showDailyCheckinSheet(state, dayIndex)
        }

        btnCompleteCta.setOnClickListener {
            // CTA placeholder only (no extra feature scope)
        }
    }

    override fun onResume() {
        super.onResume()
        renderSdc()
    }

    private fun renderSdc() {
        val state = repository.load(userId())
        if (state == null) {
            showChallengeCard()
            return
        }

        if (state.dailyScores.getOrNull(20) != null) {
            showComplete(state)
        } else {
            showActive(state)
        }
    }

    private fun showChallengeCard() {
        stateChallenge.visibility = View.VISIBLE
        stateEnrollment.visibility = View.GONE
        stateActive.visibility = View.GONE
        stateComplete.visibility = View.GONE
    }

    private fun showEnrollment() {
        stateChallenge.visibility = View.GONE
        stateEnrollment.visibility = View.VISIBLE
        stateActive.visibility = View.GONE
        stateComplete.visibility = View.GONE
    }

    private fun showActive(state: SdcState) {
        stateChallenge.visibility = View.GONE
        stateEnrollment.visibility = View.GONE
        stateActive.visibility = View.VISIBLE
        stateComplete.visibility = View.GONE

        val dayIndex = SdcRules.dayIndexFromEnrollment(state.enrollmentDateIso)
        val safeDayIndex = dayIndex.coerceIn(0, 20)
        val dayNum = safeDayIndex + 1
        val total = SdcRules.totalScore(state.dailyScores)
        val possibleSoFar = dayNum * 5
        val streak = SdcRules.currentStreak(state.dailyScores)
        val submittedToday = dayIndex in 0..20 && state.dailyScores[dayIndex] != null

        tvActiveDay.text = "Day $dayNum / 21"
        tvActiveScore.text = "$total / $possibleSoFar pts"
        tvActiveStreak.text = "🔥 $streak days"
        tvActiveMotivation.text = openingLineProvider.openingLine(dayNum)

        progressDays.max = 21
        progressDays.progress = dayNum.coerceIn(0, 21)

        btnDailyCheckIn.isEnabled = !submittedToday && dayIndex in 0..20
        btnDailyCheckIn.text = if (submittedToday) "Check-in done · Come back tomorrow" else "Complete Today's Check-in"
        tvCheckinLocked.visibility = if (submittedToday) View.VISIBLE else View.GONE
        tvCheckinLocked.text = "Check-in done · Come back tomorrow"

        renderProgressDots(gridActive, state.dailyScores, dayIndex)
    }

    private fun showComplete(state: SdcState) {
        stateChallenge.visibility = View.GONE
        stateEnrollment.visibility = View.GONE
        stateActive.visibility = View.GONE
        stateComplete.visibility = View.VISIBLE

        val total = SdcRules.totalScore(state.dailyScores)
        if (total == SdcRules.PERFECT_TOTAL_SCORE) {
            tvCompleteIcon.text = "🏆"
            tvCompleteTitle.text = "Elite Sleep Performer"
            tvCompleteSubtitle.text = "You've mastered the fundamentals of sleep."
            btnCompleteCta.text = "Unlock 66-Day Advanced Challenge →"
        } else {
            tvCompleteIcon.text = "🌙"
            tvCompleteTitle.text = "Your sleep still needs structure"
            tvCompleteSubtitle.text = "You scored $total/105. SleepAlfa is here to guide you further."
            btnCompleteCta.text = "Explore SleepAlfa Support →"
        }

        renderProgressDots(gridComplete, state.dailyScores, -1)
    }

    private fun submitEnrollment() {
        etName.error = null
        etPhone.error = null
        etCity.error = null
        tvConsentError.visibility = View.GONE

        val fullName = etName.text.toString().trim()
        val phone = etPhone.text.toString().trim()
        val email = etEmail.text.toString().trim().ifBlank { null }
        val city = etCity.text.toString().trim()
        val primaryGoal = etPrimaryGoal.text.toString().trim()

        var valid = true
        if (fullName.isBlank()) {
            etName.error = "Required"
            valid = false
        }
        if (phone.isBlank()) {
            etPhone.error = "Required"
            valid = false
        }
        if (city.isBlank()) {
            etCity.error = "Required"
            valid = false
        }
        if (!cbConsent.isChecked) {
            tvConsentError.text = "Consent is required"
            tvConsentError.visibility = View.VISIBLE
            valid = false
        }
        if (!valid) return

        val issues = mutableListOf<String>()
        if (cbIssueFallAsleep.isChecked) issues.add("Difficulty falling asleep")
        if (cbIssueWakeMidnight.isChecked) issues.add("Waking mid-night")
        if (cbIssueSnoring.isChecked) issues.add("Snoring")
        if (cbIssueTiredAfterSleep.isChecked) issues.add("Tired after sleep")
        if (cbIssueDaytimeSleepiness.isChecked) issues.add("Daytime sleepiness")
        if (cbIssueIrregularSchedule.isChecked) issues.add("Irregular schedule")
        if (cbIssueStressAnxiety.isChecked) issues.add("Stress/anxiety")
        if (cbIssueNotSure.isChecked) issues.add("Not sure")

        repository.enroll(
            userId(),
            EnrollmentFormData(
                fullName = fullName,
                phone = phone,
                email = email,
                city = city,
                sleepQualityRating = spinnerSleepQuality.selectedItem.toString(),
                sleepIssues = issues,
                averageHours = spinnerAvgHours.selectedItem.toString(),
                commitment = spinnerCommitment.selectedItem.toString(),
                travelConflict = spinnerTravelConflict.selectedItem.toString(),
                primaryGoal = primaryGoal,
                consentAccepted = true
            )
        )
        renderSdc()
    }

    private fun showRulesBottomSheet() {
        val dialog = BottomSheetDialog(requireContext())
        val view = layoutInflater.inflate(R.layout.bottom_sheet_sdc_rules, null)
        dialog.setContentView(view)

        view.findViewById<TextView>(R.id.tv_rules_body).text =
            rulesLines.mapIndexed { idx, line -> "${idx + 1}. $line" }.joinToString("\n") +
                "\n\nWinning criteria\n105/105 = Elite Sleep Performer"

        view.findViewById<TextView>(R.id.tv_rules_close).setOnClickListener { dialog.dismiss() }
        view.findViewById<Button>(R.id.btn_rules_start).setOnClickListener {
            dialog.dismiss()
            showEnrollment()
        }
        dialog.show()
    }

    private fun showDailyCheckinSheet(state: SdcState, dayIndex: Int) {
        if (dayIndex !in 0..20) return
        if (state.dailyScores[dayIndex] != null) return

        val dialog = BottomSheetDialog(requireContext())
        val view = layoutInflater.inflate(R.layout.bottom_sheet_sdc_checkin, null)
        dialog.setContentView(view)

        val dayNum = dayIndex + 1
        view.findViewById<TextView>(R.id.tv_checkin_day).text = "Day $dayNum / 21"
        view.findViewById<TextView>(R.id.tv_checkin_motivation).text = openingLineProvider.openingLine(dayNum)

        val g1 = view.findViewById<RadioGroup>(R.id.rg_b1)
        val g2 = view.findViewById<RadioGroup>(R.id.rg_b2)
        val g3 = view.findViewById<RadioGroup>(R.id.rg_b3)
        val g4 = view.findViewById<RadioGroup>(R.id.rg_b4)
        val g5 = view.findViewById<RadioGroup>(R.id.rg_b5)
        val groups = listOf(g1, g2, g3, g4, g5)

        val btnSubmit = view.findViewById<Button>(R.id.btn_checkin_submit)
        val tvStatus = view.findViewById<TextView>(R.id.tv_checkin_status)

        val update = {
            btnSubmit.isEnabled = groups.all { it.checkedRadioButtonId != -1 }
        }
        groups.forEach { it.setOnCheckedChangeListener { _, _ -> update() } }
        update()

        btnSubmit.setOnClickListener {
            val answers = groups.map { group ->
                val rb = group.findViewById<RadioButton>(group.checkedRadioButtonId)
                rb.text.toString().equals("YES", ignoreCase = true)
            }
            val dayScore = scoreCalculator.score(answers)
            val ok = repository.submitToday(userId(), dayIndex, dayScore)
            if (ok) {
                tvStatus.text = "$dayScore/5 today"
                btnSubmit.isEnabled = false
                view.postDelayed({
                    dialog.dismiss()
                    renderSdc()
                }, 750)
            }
        }

        dialog.show()
    }

    private fun renderProgressDots(grid: GridLayout, scores: List<Int?>, todayIndex: Int) {
        grid.removeAllViews()
        grid.columnCount = 7
        repeat(21) { i ->
            val dot = TextView(requireContext())
            dot.layoutParams = GridLayout.LayoutParams().apply {
                width = dp(16)
                height = dp(16)
                setMargins(dp(5), dp(5), dp(5), dp(5))
                setGravity(Gravity.CENTER)
            }
            dot.background = buildDotBackground(scores[i], i == todayIndex)
            grid.addView(dot)
        }
    }

    private fun buildDotBackground(score: Int?, isToday: Boolean): GradientDrawable {
        val fill = when {
            score == null -> Color.TRANSPARENT
            score == 5 -> ContextCompat.getColor(requireContext(), R.color.sdc_green_dark)
            score in 3..4 -> ContextCompat.getColor(requireContext(), R.color.sdc_green_medium)
            score in 1..2 -> ContextCompat.getColor(requireContext(), R.color.sdc_green_light)
            else -> ContextCompat.getColor(requireContext(), R.color.sdc_gray_outline)
        }
        val stroke = when {
            isToday -> ContextCompat.getColor(requireContext(), R.color.emerald_green)
            score == null -> ContextCompat.getColor(requireContext(), R.color.sdc_gray_outline)
            else -> Color.TRANSPARENT
        }
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
            setStroke(if (isToday || score == null) dp(2) else 0, stroke)
        }
    }

    private fun setSpinnerItems(spinner: Spinner, items: List<String>) {
        val adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_item, items)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner.adapter = adapter
    }

    private fun userId(): String = FirebaseAuth.getInstance().currentUser?.uid ?: "local_user"

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun populateHardcodedGoals(view: View) {
        view.findViewById<TextView>(R.id.txt_streak_count).text =
            getString(R.string.goals_streak_days, 5)
        view.findViewById<TextView>(R.id.txt_goals_met).text =
            getString(R.string.goals_met_format, 2, 4)
        setGoalProgress(view, R.id.txt_goal_duration_pct, R.id.progress_duration, 75)
        setGoalProgress(view, R.id.txt_goal_bedtime_pct, R.id.progress_bedtime, 60)
        setGoalProgress(view, R.id.txt_goal_deep_pct, R.id.progress_deep, 45)
        setGoalProgress(view, R.id.txt_goal_score_pct, R.id.progress_score, 82)
    }

    private fun setGoalProgress(view: View, textId: Int, progressId: Int, pct: Int) {
        view.findViewById<TextView>(textId).text = getString(R.string.goals_progress_format, pct)
        view.findViewById<ProgressBar>(progressId).progress = pct
    }
}

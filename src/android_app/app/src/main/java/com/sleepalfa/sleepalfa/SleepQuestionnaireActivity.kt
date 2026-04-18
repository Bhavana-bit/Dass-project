package com.sleepalfa.sleepalfa

import android.app.TimePickerDialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.slider.Slider
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.firebase.auth.ktx.auth
import com.google.firebase.ktx.Firebase
import com.sleepalfa.sleepalfa.data.FirestoreUserRepository
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

/**
 * Sleep Profile Questionnaire - shown after the basic onboarding (profile info).
 *
 * Collects 14 sleep-related data points across 5 pages:
 *   Page 1: Sleep Schedule - wake time, bedtime, hours of sleep
 *   Page 2: Sleep Quality  - SOL, awakenings, WASO, morning freshness
 *   Page 3: Daytime Impact - sleepiness, weekend sleep difference
 *   Page 4: Lifestyle      - caffeine (toggle + timing), screen time, exercise
 *   Page 5: Health         - stress scale, snoring/breathing issues
 *
 * All answers are saved as a flat map under users/{uid}.sleepQuestionnaire
 * in Firestore, accessible by the backend via get_user_profile().
 */
class SleepQuestionnaireActivity : AppCompatActivity() {

    private var currentStep = 1
    private val totalSteps = 5

    // Time values
    private var wakeHour = -1
    private var wakeMinute = -1
    private var bedHour = -1
    private var bedMinute = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_sleep_questionnaire)

        val btnContinue = findViewById<MaterialButton>(R.id.btn_sq_continue)
        val btnBack = findViewById<MaterialButton>(R.id.btn_sq_back)
        val txtSkip = findViewById<TextView>(R.id.text_sq_skip)

        // ── Time pickers ──────────────────────────────────────────────
        val editWakeTime = findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.edit_sq_wake_time)
        val editBedTime = findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.edit_sq_bed_time)

        editWakeTime.setOnClickListener { showTimePicker(editWakeTime, isWake = true) }
        editBedTime.setOnClickListener { showTimePicker(editBedTime, isWake = false) }

        // ── Slider live label ─────────────────────────────────────────
        val slider = findViewById<Slider>(R.id.slider_sq_hours)
        val hoursLabel = findViewById<TextView>(R.id.text_sq_hours_value)

        hoursLabel.text = getString(R.string.sleep_q_hours_value, slider.value)
        slider.addOnChangeListener { _, value, _ ->
            hoursLabel.text = getString(R.string.sleep_q_hours_value, value)
        }

        // ── Caffeine toggle → show/hide timing chips ──────────────────
        val caffeineSwitch = findViewById<SwitchMaterial>(R.id.switch_sq_caffeine)
        val caffeineTimingLayout = findViewById<View>(R.id.layout_sq_caffeine_timing)

        caffeineSwitch.setOnCheckedChangeListener { _, isChecked ->
            caffeineTimingLayout.visibility = if (isChecked) View.VISIBLE else View.GONE
        }

        updateStepVisibility()

        // ── Navigation ────────────────────────────────────────────────
        btnContinue.setOnClickListener {
            if (currentStep < totalSteps) {
                currentStep++
                updateStepVisibility()
            } else {
                btnContinue.isEnabled = false
                saveAndContinue(btnContinue)
            }
        }

        btnBack.setOnClickListener {
            if (currentStep > 1) {
                currentStep--
                updateStepVisibility()
            }
        }

        txtSkip.setOnClickListener {
            finishQuestionnaire()
        }
    }

    // ── Time Picker ───────────────────────────────────────────────────

    private fun showTimePicker(editText: com.google.android.material.textfield.TextInputEditText, isWake: Boolean) {
        val cal = Calendar.getInstance()
        val defaultHour = if (isWake) {
            if (wakeHour >= 0) wakeHour else 7
        } else {
            if (bedHour >= 0) bedHour else 23
        }
        val defaultMin = if (isWake) {
            if (wakeMinute >= 0) wakeMinute else 0
        } else {
            if (bedMinute >= 0) bedMinute else 0
        }

        val picker = TimePickerDialog(this, { _, hour, minute ->
            if (isWake) {
                wakeHour = hour
                wakeMinute = minute
            } else {
                bedHour = hour
                bedMinute = minute
            }
            editText.setText(String.format(Locale.getDefault(), "%02d:%02d", hour, minute))
            updateSleepHours()
        }, defaultHour, defaultMin, true)
        picker.show()
    }

    private fun updateSleepHours() {
        if (wakeHour >= 0 && bedHour >= 0) {
            var durationHours = wakeHour - bedHour
            var durationMinutes = wakeMinute - bedMinute
            if (durationMinutes < 0) {
                durationHours -= 1
                durationMinutes += 60
            }
            if (durationHours < 0) {
                durationHours += 24
            }
            val totalHours = durationHours + (durationMinutes / 60.0)
            
            val slider = findViewById<Slider>(R.id.slider_sq_hours)
            val hoursLabel = findViewById<TextView>(R.id.text_sq_hours_value)
            
            if (slider != null && hoursLabel != null) {
                val roundedHours = (Math.round(totalHours * 2) / 2.0).toFloat()
                val clampedHours = roundedHours.coerceIn(slider.valueFrom, slider.valueTo)
                slider.value = clampedHours
                hoursLabel.text = getString(R.string.sleep_q_hours_value, clampedHours)
            }
        }
    }

    // ── Step Visibility ───────────────────────────────────────────────

    private fun updateStepVisibility() {
        val step1 = findViewById<View>(R.id.sq_step1_schedule)
        val step2 = findViewById<View>(R.id.sq_step2_quality)
        val step3 = findViewById<View>(R.id.sq_step3_daytime)
        val step4 = findViewById<View>(R.id.sq_step4_lifestyle)
        val step5 = findViewById<View>(R.id.sq_step5_health)
        val btnBack = findViewById<MaterialButton>(R.id.btn_sq_back)
        val btnContinue = findViewById<MaterialButton>(R.id.btn_sq_continue)
        val progress = findViewById<ProgressBar>(R.id.progress_sleep_q)
        val stepText = findViewById<TextView>(R.id.text_sq_step_indicator)

        step1.visibility = if (currentStep == 1) View.VISIBLE else View.GONE
        step2.visibility = if (currentStep == 2) View.VISIBLE else View.GONE
        step3.visibility = if (currentStep == 3) View.VISIBLE else View.GONE
        step4.visibility = if (currentStep == 4) View.VISIBLE else View.GONE
        step5.visibility = if (currentStep == 5) View.VISIBLE else View.GONE

        btnBack.visibility = if (currentStep > 1) View.VISIBLE else View.GONE
        btnContinue.text = if (currentStep == totalSteps) {
            getString(R.string.sleep_q_finish)
        } else {
            getString(R.string.sleep_q_continue)
        }

        progress.progress = currentStep
        stepText.text = getString(R.string.sleep_q_step_format, currentStep, totalSteps)
    }

    // ── Chip helpers (same pattern as OnboardingActivity) ─────────────

    private fun getSelectedSingleChipText(chipGroupId: Int): String {
        val chipGroup = findViewById<ChipGroup>(chipGroupId)
        val checkedId = chipGroup.checkedChipId
        if (checkedId == View.NO_ID) return ""
        return chipGroup.findViewById<Chip>(checkedId)?.text?.toString() ?: ""
    }

    // ── Save questionnaire data ──────────────────────────────────────

    private fun saveAndContinue(btnContinue: View) {
        val slider = findViewById<Slider>(R.id.slider_sq_hours)
        val caffeineSwitch = findViewById<SwitchMaterial>(R.id.switch_sq_caffeine)

        val data = mutableMapOf<String, Any>()

        // Page 1: Schedule
        if (wakeHour >= 0) {
            data["wakeTime"] = String.format(Locale.getDefault(), "%02d:%02d", wakeHour, wakeMinute)
        }
        if (bedHour >= 0) {
            data["bedTime"] = String.format(Locale.getDefault(), "%02d:%02d", bedHour, bedMinute)
        }
        data["hoursOfSleep"] = slider.value.toDouble()

        // Page 2: Quality
        data["sleepOnsetLatency"] = getSelectedSingleChipText(R.id.chip_group_sq_sol)
        data["awakeningsPerNight"] = getSelectedSingleChipText(R.id.chip_group_sq_awakenings)
        data["wakeAfterSleepOnset"] = getSelectedSingleChipText(R.id.chip_group_sq_waso)
        data["morningFreshness"] = getSelectedSingleChipText(R.id.chip_group_sq_freshness)

        // Page 3: Daytime
        data["daytimeSleepiness"] = getSelectedSingleChipText(R.id.chip_group_sq_sleepiness)
        data["weekendSleepDifference"] = getSelectedSingleChipText(R.id.chip_group_sq_weekend)

        // Page 4: Lifestyle
        data["caffeineConsumer"] = caffeineSwitch.isChecked
        if (caffeineSwitch.isChecked) {
            data["caffeineTiming"] = getSelectedSingleChipText(R.id.chip_group_sq_caffeine)
        }
        data["screenBeforeBed"] = getSelectedSingleChipText(R.id.chip_group_sq_screen)
        data["exerciseFrequency"] = getSelectedSingleChipText(R.id.chip_group_sq_exercise)

        // Page 5: Health
        data["stressAffectingSleep"] = getSelectedSingleChipText(R.id.chip_group_sq_stress)
        data["snoringOrBreathingIssues"] = getSelectedSingleChipText(R.id.chip_group_sq_snoring)

        lifecycleScope.launch {
            try {
                FirestoreUserRepository.saveSleepQuestionnaire(data)
            } catch (_: Exception) {
                // Best-effort - data saved offline via Firestore cache
            }
            finishQuestionnaire()
        }
    }

    private fun finishQuestionnaire() {
        AppPreferences.setOnboardingComplete(this, true)
        val uid = Firebase.auth.currentUser?.uid ?: ""
        AppPreferences.setInitialSetupDone(this, uid, true)
        val intent = Intent(this, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_NAVIGATE_TO_SCANNER, true)
        }
        startActivity(intent)
        finish()
    }
}

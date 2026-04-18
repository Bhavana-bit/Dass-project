package com.sleepalfa.sleepalfa

import android.app.TimePickerDialog
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.slider.Slider
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.textfield.TextInputEditText
import com.sleepalfa.sleepalfa.data.FirestoreUserRepository
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

/**
 * Allows the user to edit their onboarding sleep preferences
 * (sleep goals, occupation, health conditions) after sign-up.
 * Navigated to from [ProfileFragment].
 */
class EditSleepPreferencesFragment : Fragment(R.layout.fragment_edit_sleep_preferences) {

    // ── Canonical key ↔ display-text mappings (same as OnboardingActivity) ──

    private val goalKeyToDisplay = mapOf(
        "better_sleep" to "Better Sleep Quality",
        "consistent_schedule" to "Consistent Schedule",
        "reduce_snoring" to "Reduce Snoring",
        "manage_insomnia" to "Manage Insomnia",
        "track_patterns" to "Track Sleep Patterns",
        "improve_energy" to "Improve Daytime Energy"
    )

    private val occupationKeyToDisplay = mapOf(
        "student" to "Student",
        "office_worker" to "Office Worker",
        "shift_worker" to "Shift Worker",
        "remote_worker" to "Remote Worker",
        "healthcare" to "Healthcare",
        "other" to "Other"
    )

    private val conditionKeyToDisplay = mapOf(
        "sleep_apnea" to "Sleep Apnea",
        "insomnia" to "Insomnia",
        "restless_legs" to "Restless Legs Syndrome",
        "narcolepsy" to "Narcolepsy",
        "anxiety_stress" to "Anxiety / Stress",
        "none" to "None of the above"
    )

    // Time values
    private var wakeHour = -1
    private var wakeMinute = -1
    private var bedHour = -1
    private var bedMinute = -1

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val chipGroupGoals = view.findViewById<ChipGroup>(R.id.chip_group_goals)
        val chipGroupOccupation = view.findViewById<ChipGroup>(R.id.chip_group_occupation)
        val chipGroupConditions = view.findViewById<ChipGroup>(R.id.chip_group_conditions)

        // Sleep Questionnaire Views
        val editWakeTime = view.findViewById<TextInputEditText>(R.id.edit_sq_wake_time)
        val editBedTime = view.findViewById<TextInputEditText>(R.id.edit_sq_bed_time)
        val sliderHours = view.findViewById<Slider>(R.id.slider_sq_hours)
        val hoursLabel = view.findViewById<TextView>(R.id.text_sq_hours_value)
        val caffeineSwitch = view.findViewById<SwitchMaterial>(R.id.switch_sq_caffeine)
        val caffeineTimingLayout = view.findViewById<View>(R.id.layout_sq_caffeine_timing)

        val btnSave = view.findViewById<MaterialButton>(R.id.btn_save_preferences)

        // ── Setup Questionnaire UI Listeners ──

        editWakeTime.setOnClickListener { showTimePicker(editWakeTime, isWake = true) }
        editBedTime.setOnClickListener { showTimePicker(editBedTime, isWake = false) }

        sliderHours.addOnChangeListener { _, value, _ ->
            hoursLabel.text = getString(R.string.sleep_q_hours_value, value)
        }

        caffeineSwitch.setOnCheckedChangeListener { _, isChecked ->
            caffeineTimingLayout.visibility = if (isChecked) View.VISIBLE else View.GONE
        }

        // ── Load existing preferences from Firestore ──
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                // 1. Load Onboarding Extras
                val extras = FirestoreUserRepository.loadOnboardingExtras()
                if (extras != null && isAdded) {
                    for (key in extras.sleepGoals) {
                        goalKeyToDisplay[key]?.let { checkChipByText(chipGroupGoals, it) }
                    }
                    occupationKeyToDisplay[extras.occupation]?.let { checkChipByText(chipGroupOccupation, it) }
                    for (key in extras.healthConditions) {
                        conditionKeyToDisplay[key]?.let { checkChipByText(chipGroupConditions, it) }
                    }
                }

                // 2. Load Sleep Questionnaire
                val questionnaire = FirestoreUserRepository.loadSleepQuestionnaire()
                if (questionnaire != null && isAdded) {
                    // Schedule
                    (questionnaire["wakeTime"] as? String)?.let {
                        editWakeTime.setText(it)
                        val parts = it.split(":")
                        if (parts.size == 2) {
                            wakeHour = parts[0].toIntOrNull() ?: -1
                            wakeMinute = parts[1].toIntOrNull() ?: -1
                        }
                    }
                    (questionnaire["bedTime"] as? String)?.let {
                        editBedTime.setText(it)
                        val parts = it.split(":")
                        if (parts.size == 2) {
                            bedHour = parts[0].toIntOrNull() ?: -1
                            bedMinute = parts[1].toIntOrNull() ?: -1
                        }
                    }
                    (questionnaire["hoursOfSleep"] as? Number)?.let {
                        sliderHours.value = it.toFloat()
                        hoursLabel.text = getString(R.string.sleep_q_hours_value, it.toFloat())
                    }

                    // Quality
                    (questionnaire["sleepOnsetLatency"] as? String)?.let { checkChipByText(view.findViewById(R.id.chip_group_sq_sol), it) }
                    (questionnaire["awakeningsPerNight"] as? String)?.let { checkChipByText(view.findViewById(R.id.chip_group_sq_awakenings), it) }
                    (questionnaire["wakeAfterSleepOnset"] as? String)?.let { checkChipByText(view.findViewById(R.id.chip_group_sq_waso), it) }
                    (questionnaire["morningFreshness"] as? String)?.let { checkChipByText(view.findViewById(R.id.chip_group_sq_freshness), it) }

                    // Daytime
                    (questionnaire["daytimeSleepiness"] as? String)?.let { checkChipByText(view.findViewById(R.id.chip_group_sq_sleepiness), it) }
                    (questionnaire["weekendSleepDifference"] as? String)?.let { checkChipByText(view.findViewById(R.id.chip_group_sq_weekend), it) }

                    // Lifestyle
                    (questionnaire["caffeineConsumer"] as? Boolean)?.let { caffeineSwitch.isChecked = it }
                    if (caffeineSwitch.isChecked) {
                        (questionnaire["caffeineTiming"] as? String)?.let { checkChipByText(view.findViewById(R.id.chip_group_sq_caffeine), it) }
                    }
                    (questionnaire["screenBeforeBed"] as? String)?.let { checkChipByText(view.findViewById(R.id.chip_group_sq_screen), it) }
                    (questionnaire["exerciseFrequency"] as? String)?.let { checkChipByText(view.findViewById(R.id.chip_group_sq_exercise), it) }

                    // Health
                    (questionnaire["stressAffectingSleep"] as? String)?.let { checkChipByText(view.findViewById(R.id.chip_group_sq_stress), it) }
                    (questionnaire["snoringOrBreathingIssues"] as? String)?.let { checkChipByText(view.findViewById(R.id.chip_group_sq_snoring), it) }
                }
            } catch (_: Exception) { /* offline / no cache */ }
        }

        // ── Save updated preferences ──
        btnSave.setOnClickListener {
            // Read onboarding extras
            val goals = getSelectedChipTexts(chipGroupGoals).map { goalToKey(it) }
            val occupation = occupationToKey(getSelectedSingleChipText(chipGroupOccupation))
            val conditions = getSelectedChipTexts(chipGroupConditions).map { conditionToKey(it) }

            // Read sleep questionnaire
            val questionnaireData = mutableMapOf<String, Any>()
            if (wakeHour >= 0) questionnaireData["wakeTime"] = String.format(Locale.getDefault(), "%02d:%02d", wakeHour, wakeMinute)
            if (bedHour >= 0) questionnaireData["bedTime"] = String.format(Locale.getDefault(), "%02d:%02d", bedHour, bedMinute)
            questionnaireData["hoursOfSleep"] = sliderHours.value.toDouble()

            questionnaireData["sleepOnsetLatency"] = getSelectedSingleChipText(view.findViewById(R.id.chip_group_sq_sol))
            questionnaireData["awakeningsPerNight"] = getSelectedSingleChipText(view.findViewById(R.id.chip_group_sq_awakenings))
            questionnaireData["wakeAfterSleepOnset"] = getSelectedSingleChipText(view.findViewById(R.id.chip_group_sq_waso))
            questionnaireData["morningFreshness"] = getSelectedSingleChipText(view.findViewById(R.id.chip_group_sq_freshness))
            questionnaireData["daytimeSleepiness"] = getSelectedSingleChipText(view.findViewById(R.id.chip_group_sq_sleepiness))
            questionnaireData["weekendSleepDifference"] = getSelectedSingleChipText(view.findViewById(R.id.chip_group_sq_weekend))
            
            questionnaireData["caffeineConsumer"] = caffeineSwitch.isChecked
            if (caffeineSwitch.isChecked) {
                questionnaireData["caffeineTiming"] = getSelectedSingleChipText(view.findViewById(R.id.chip_group_sq_caffeine))
            }
            questionnaireData["screenBeforeBed"] = getSelectedSingleChipText(view.findViewById(R.id.chip_group_sq_screen))
            questionnaireData["exerciseFrequency"] = getSelectedSingleChipText(view.findViewById(R.id.chip_group_sq_exercise))
            questionnaireData["stressAffectingSleep"] = getSelectedSingleChipText(view.findViewById(R.id.chip_group_sq_stress))
            questionnaireData["snoringOrBreathingIssues"] = getSelectedSingleChipText(view.findViewById(R.id.chip_group_sq_snoring))

            btnSave.isEnabled = false
            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    val extras = mapOf(
                        "sleepGoals" to goals,
                        "occupation" to occupation,
                        "healthConditions" to conditions
                    )
                    FirestoreUserRepository.saveOnboardingExtras(extras)
                    FirestoreUserRepository.saveSleepQuestionnaire(questionnaireData)
                    
                    if (isAdded) {
                        Toast.makeText(requireContext(), R.string.sleep_preferences_saved, Toast.LENGTH_SHORT).show()
                        findNavController().popBackStack()
                    }
                } catch (e: Exception) {
                    if (isAdded) {
                        Toast.makeText(requireContext(), R.string.sleep_preferences_save_failed, Toast.LENGTH_SHORT).show()
                    }
                } finally {
                    if (isAdded) btnSave.isEnabled = true
                }
            }
        }
    }

    // ── Helpers ──────────────────────────────────────────────────

    /** Check (select) a chip inside [chipGroup] whose text matches [text]. */
    private fun checkChipByText(chipGroup: ChipGroup, text: String) {
        for (i in 0 until chipGroup.childCount) {
            val chip = chipGroup.getChildAt(i) as? Chip ?: continue
            if (chip.text.toString() == text) {
                chip.isChecked = true
                break
            }
        }
    }

    /** Return the display texts of all checked chips in a multi-select ChipGroup. */
    private fun getSelectedChipTexts(chipGroup: ChipGroup): List<String> {
        val selected = mutableListOf<String>()
        for (id in chipGroup.checkedChipIds) {
            val chip = chipGroup.findViewById<Chip>(id)
            chip?.text?.toString()?.let { selected.add(it) }
        }
        return selected
    }

    /** Return the display text of the single checked chip (for single-select groups). */
    private fun getSelectedSingleChipText(chipGroup: ChipGroup): String {
        val checkedId = chipGroup.checkedChipId
        if (checkedId == View.NO_ID) return ""
        return chipGroup.findViewById<Chip>(checkedId)?.text?.toString() ?: ""
    }

    private fun showTimePicker(editText: TextInputEditText, isWake: Boolean) {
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

        val picker = TimePickerDialog(requireContext(), { _, hour, minute ->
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
            
            val slider = view?.findViewById<Slider>(R.id.slider_sq_hours)
            val hoursLabel = view?.findViewById<TextView>(R.id.text_sq_hours_value)
            
            if (slider != null && hoursLabel != null) {
                // Round to nearest 0.5 to match slider stepSize
                val roundedHours = (Math.round(totalHours * 2) / 2.0).toFloat()
                val clampedHours = roundedHours.coerceIn(slider.valueFrom, slider.valueTo)
                slider.value = clampedHours
                hoursLabel.text = getString(R.string.sleep_q_hours_value, clampedHours)
            }
        }
    }

    // ── Canonical key mappings (mirrors OnboardingActivity) ──────

    private fun goalToKey(display: String): String = when (display) {
        "Better Sleep Quality" -> "better_sleep"
        "Consistent Schedule" -> "consistent_schedule"
        "Reduce Snoring" -> "reduce_snoring"
        "Manage Insomnia" -> "manage_insomnia"
        "Track Sleep Patterns" -> "track_patterns"
        "Improve Daytime Energy" -> "improve_energy"
        else -> display.lowercase().replace(" ", "_")
    }

    private fun occupationToKey(display: String): String = when (display) {
        "Student" -> "student"
        "Office Worker" -> "office_worker"
        "Shift Worker" -> "shift_worker"
        "Remote Worker" -> "remote_worker"
        "Healthcare" -> "healthcare"
        "Other" -> "other"
        else -> display.lowercase().replace(" ", "_")
    }

    private fun conditionToKey(display: String): String = when (display) {
        "Sleep Apnea" -> "sleep_apnea"
        "Insomnia" -> "insomnia"
        "Restless Legs Syndrome" -> "restless_legs"
        "Narcolepsy" -> "narcolepsy"
        "Anxiety / Stress" -> "anxiety_stress"
        "None of the above" -> "none"
        else -> display.lowercase().replace(" ", "_")
    }
}

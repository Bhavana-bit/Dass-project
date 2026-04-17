package com.sleepalfa.sleepalfa

import android.app.DatePickerDialog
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
import com.google.android.material.textfield.TextInputEditText
import com.google.firebase.auth.ktx.auth
import com.google.firebase.ktx.Firebase
import com.sleepalfa.sleepalfa.data.FirestoreUserRepository
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * Multi-step onboarding shown after sign-up.
 * Step 1: Basic info (DOB/age, weight, height, gender)
 * Step 2: Sleep goals
 * Step 3: Occupation / lifestyle
 * Step 4: Health conditions
 */
class OnboardingActivity : AppCompatActivity() {

    private var currentStep = 1
    private val totalSteps = 4

    private var selectedDobYear = 0
    private var selectedDobMonth = 0
    private var selectedDobDay = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_onboarding)

        val btnContinue = findViewById<MaterialButton>(R.id.btn_onboard_continue)
        val btnBack = findViewById<MaterialButton>(R.id.btn_onboard_back)
        val txtSkip = findViewById<TextView>(R.id.text_onboard_skip)
        val errorText = findViewById<TextView>(R.id.text_onboard_error)

        // DOB picker
        val editDob = findViewById<TextInputEditText>(R.id.edit_onboard_dob)
        editDob.setOnClickListener { showDatePicker(editDob) }

        updateStepVisibility()

        btnContinue.setOnClickListener {
            errorText.visibility = View.GONE
            if (currentStep < totalSteps) {
                currentStep++
                updateStepVisibility()
            } else {
                btnContinue.isEnabled = false
                saveProfileAndContinue(btnContinue)
            }
        }

        btnBack.setOnClickListener {
            if (currentStep > 1) {
                currentStep--
                updateStepVisibility()
            }
        }

        txtSkip.setOnClickListener {
            finishOnboarding()
        }
    }

    private fun showDatePicker(editDob: TextInputEditText) {
        val cal = Calendar.getInstance()
        val year = if (selectedDobYear > 0) selectedDobYear else cal.get(Calendar.YEAR) - 25
        val month = if (selectedDobMonth > 0) selectedDobMonth - 1 else cal.get(Calendar.MONTH)
        val day = if (selectedDobDay > 0) selectedDobDay else cal.get(Calendar.DAY_OF_MONTH)

        val picker = DatePickerDialog(this, { _, y, m, d ->
            selectedDobYear = y
            selectedDobMonth = m + 1
            selectedDobDay = d
            editDob.setText(String.format("%02d/%02d/%04d", d, m + 1, y))
        }, year, month, day)
        picker.datePicker.maxDate = System.currentTimeMillis()
        picker.show()
    }

    private fun calculateAge(): Int {
        if (selectedDobYear == 0) return 0
        val today = Calendar.getInstance()
        var age = today.get(Calendar.YEAR) - selectedDobYear
        if (today.get(Calendar.MONTH) + 1 < selectedDobMonth ||
            (today.get(Calendar.MONTH) + 1 == selectedDobMonth && today.get(Calendar.DAY_OF_MONTH) < selectedDobDay)) {
            age--
        }
        return age
    }

    private fun updateStepVisibility() {
        val step1 = findViewById<View>(R.id.step1_basic_info)
        val step2 = findViewById<View>(R.id.step2_sleep_goals)
        val step3 = findViewById<View>(R.id.step3_occupation)
        val step4 = findViewById<View>(R.id.step4_conditions)
        val btnBack = findViewById<MaterialButton>(R.id.btn_onboard_back)
        val btnContinue = findViewById<MaterialButton>(R.id.btn_onboard_continue)
        val progress = findViewById<ProgressBar>(R.id.progress_onboarding)
        val stepText = findViewById<TextView>(R.id.text_step_indicator)

        step1.visibility = if (currentStep == 1) View.VISIBLE else View.GONE
        step2.visibility = if (currentStep == 2) View.VISIBLE else View.GONE
        step3.visibility = if (currentStep == 3) View.VISIBLE else View.GONE
        step4.visibility = if (currentStep == 4) View.VISIBLE else View.GONE

        btnBack.visibility = if (currentStep > 1) View.VISIBLE else View.GONE
        btnContinue.text = if (currentStep == totalSteps) getString(R.string.onboarding_finish) else getString(R.string.onboarding_continue)

        progress.progress = currentStep
        stepText.text = getString(R.string.onboarding_step_format, currentStep, totalSteps)
    }

    private fun getSelectedChipTexts(chipGroupId: Int): List<String> {
        val chipGroup = findViewById<ChipGroup>(chipGroupId)
        val selected = mutableListOf<String>()
        for (id in chipGroup.checkedChipIds) {
            val chip = chipGroup.findViewById<Chip>(id)
            chip?.text?.toString()?.let { selected.add(it) }
        }
        return selected
    }

    private fun getSelectedSingleChipText(chipGroupId: Int): String {
        val chipGroup = findViewById<ChipGroup>(chipGroupId)
        val checkedId = chipGroup.checkedChipId
        if (checkedId == View.NO_ID) return ""
        return chipGroup.findViewById<Chip>(checkedId)?.text?.toString() ?: ""
    }

    private fun saveProfileAndContinue(btnContinue: View) {
        val user = Firebase.auth.currentUser
        val dob = if (selectedDobYear > 0) {
            String.format("%04d-%02d-%02d", selectedDobYear, selectedDobMonth, selectedDobDay)
        } else ""
        val weight = findViewById<TextInputEditText>(R.id.edit_onboard_weight).text.toString().trim().toDoubleOrNull()
        val height = findViewById<TextInputEditText>(R.id.edit_onboard_height).text.toString().trim().toIntOrNull()
        val gender = getSelectedSingleChipText(R.id.chip_group_gender)
        val goals = getSelectedChipTexts(R.id.chip_group_goals).map { goalToKey(it) }
        val occupation = occupationToKey(getSelectedSingleChipText(R.id.chip_group_occupation))
        val conditions = getSelectedChipTexts(R.id.chip_group_conditions).map { conditionToKey(it) }

        lifecycleScope.launch {
            try {
                val profile = FirestoreUserRepository.UserProfile(
                    email = user?.email ?: "",
                    username = user?.displayName ?: "",
                    dateOfBirth = dob,
                    weightKg = weight ?: 0.0,
                    heightCm = height ?: 0,
                    gender = gender
                )
                FirestoreUserRepository.saveProfile(profile)

                // Save additional onboarding data with canonical keys
                val extras = mapOf(
                    "sleepGoals" to goals,
                    "occupation" to occupation,
                    "healthConditions" to conditions
                )
                FirestoreUserRepository.saveOnboardingExtras(extras)
            } catch (_: Exception) {
                // Best-effort — data saved offline via Firestore cache
            }
            finishOnboarding()
        }
    }

    // ── Canonical key mappings ──────────────────────────────────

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

    private fun finishOnboarding() {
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

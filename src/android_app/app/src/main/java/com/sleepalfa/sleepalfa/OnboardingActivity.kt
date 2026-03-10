package com.sleepalfa.sleepalfa

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.textfield.TextInputEditText
import com.google.firebase.auth.ktx.auth
import com.google.firebase.ktx.Firebase
import com.sleepalfa.sleepalfa.data.FirestoreUserRepository
import kotlinx.coroutines.launch

/**
 * One-time onboarding screen shown after sign-up.
 * Collects age, weight, height, and gender, saves them to Firestore,
 * then routes the user to the device connection screen.
 */
class OnboardingActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_onboarding)

        val editAge = findViewById<TextInputEditText>(R.id.edit_onboard_age)
        val editWeight = findViewById<TextInputEditText>(R.id.edit_onboard_weight)
        val editHeight = findViewById<TextInputEditText>(R.id.edit_onboard_height)
        val spinnerGender = findViewById<Spinner>(R.id.spinner_onboard_gender)
        val errorText = findViewById<TextView>(R.id.text_onboard_error)
        val btnContinue = findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_onboard_continue)
        val txtSkip = findViewById<TextView>(R.id.text_onboard_skip)

        val genderOptions = arrayOf("Select Gender", "Male", "Female", "Other")
        spinnerGender.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, genderOptions
        )

        btnContinue.setOnClickListener {
            errorText.visibility = View.GONE

            val age = editAge.text.toString().trim().toIntOrNull()
            val weight = editWeight.text.toString().trim().toDoubleOrNull()
            val height = editHeight.text.toString().trim().toIntOrNull()
            val gender = spinnerGender.selectedItem?.toString() ?: ""

            // Basic validation — at least one field should be filled
            if (age == null && weight == null && height == null && gender == "Select Gender") {
                errorText.text = getString(R.string.error_fill_at_least_one)
                errorText.visibility = View.VISIBLE
                return@setOnClickListener
            }

            btnContinue.isEnabled = false
            saveProfileAndContinue(age, weight, height, gender, btnContinue)
        }

        txtSkip.setOnClickListener {
            finishOnboarding()
        }
    }

    private fun saveProfileAndContinue(
        age: Int?, weight: Double?, height: Int?, gender: String,
        btnContinue: View
    ) {
        val user = Firebase.auth.currentUser
        lifecycleScope.launch {
            try {
                val profile = FirestoreUserRepository.UserProfile(
                    email = user?.email ?: "",
                    username = user?.displayName ?: "",
                    age = age ?: 0,
                    weightKg = weight ?: 0.0,
                    heightCm = height ?: 0,
                    gender = if (gender == "Select Gender") "" else gender
                )
                FirestoreUserRepository.saveProfile(profile)
            } catch (e: Exception) {
                // Best-effort — profile data saved offline via Firestore cache
            }
            finishOnboarding()
        }
    }

    private fun finishOnboarding() {
        AppPreferences.setOnboardingComplete(this, true)
        val uid = Firebase.auth.currentUser?.uid ?: ""
        AppPreferences.setInitialSetupDone(this, uid, true)
        // After onboarding, go to MainActivity with auto-navigate to scanner
        val intent = Intent(this, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_NAVIGATE_TO_SCANNER, true)
        }
        startActivity(intent)
        finish()
    }
}

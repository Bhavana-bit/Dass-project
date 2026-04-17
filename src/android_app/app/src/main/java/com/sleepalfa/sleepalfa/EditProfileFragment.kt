package com.sleepalfa.sleepalfa

import android.app.DatePickerDialog
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.google.firebase.auth.ktx.auth
import com.google.firebase.ktx.Firebase
import com.sleepalfa.sleepalfa.data.FirestoreUserRepository
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * Editable profile fields — navigated to from [ProfileFragment].
 */
class EditProfileFragment : Fragment(R.layout.fragment_edit_profile) {

    private val genderOptions = arrayOf("", "Male", "Female", "Other")

    private var selectedDobYear = 0
    private var selectedDobMonth = 0
    private var selectedDobDay = 0

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val user = Firebase.auth.currentUser

        val editUsername = view.findViewById<EditText>(R.id.edit_username)
        val editDob = view.findViewById<EditText>(R.id.edit_dob)
        val editWeight = view.findViewById<EditText>(R.id.edit_weight)
        val editHeight = view.findViewById<EditText>(R.id.edit_height)
        val spinnerGender = view.findViewById<Spinner>(R.id.spinner_gender)
        val btnSave = view.findViewById<Button>(R.id.btn_save_profile)

        editDob.isFocusable = false
        editDob.setOnClickListener { showDatePicker(editDob) }

        spinnerGender.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            genderOptions
        )

        // Load existing profile
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val profile = FirestoreUserRepository.loadProfile()
                if (profile != null && isAdded) {
                    editUsername.setText(profile.username)
                    if (profile.dateOfBirth.isNotBlank()) {
                        val parts = profile.dateOfBirth.split("-")
                        if (parts.size == 3) {
                            selectedDobYear = parts[0].toIntOrNull() ?: 0
                            selectedDobMonth = parts[1].toIntOrNull() ?: 0
                            selectedDobDay = parts[2].toIntOrNull() ?: 0
                            editDob.setText(String.format("%02d/%02d/%04d", selectedDobDay, selectedDobMonth, selectedDobYear))
                        }
                    }
                    if (profile.weightKg > 0) editWeight.setText(profile.weightKg.toString())
                    if (profile.heightCm > 0) editHeight.setText(profile.heightCm.toString())
                    val idx = genderOptions.indexOf(profile.gender)
                    if (idx >= 0) spinnerGender.setSelection(idx)
                }
            } catch (_: Exception) { /* offline / no cache */ }
        }

        btnSave.setOnClickListener {
            val dob = if (selectedDobYear > 0) {
                String.format("%04d-%02d-%02d", selectedDobYear, selectedDobMonth, selectedDobDay)
            } else ""

            val profile = FirestoreUserRepository.UserProfile(
                email = user?.email ?: "",
                username = editUsername.text.toString().trim(),
                dateOfBirth = dob,
                weightKg = editWeight.text.toString().trim().toDoubleOrNull() ?: 0.0,
                heightCm = editHeight.text.toString().trim().toIntOrNull() ?: 0,
                gender = spinnerGender.selectedItem?.toString() ?: ""
            )

            btnSave.isEnabled = false
            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    FirestoreUserRepository.saveProfile(profile)
                    if (isAdded) {
                        Toast.makeText(requireContext(), R.string.profile_saved, Toast.LENGTH_SHORT).show()
                        findNavController().popBackStack()
                    }
                } catch (e: Exception) {
                    if (isAdded) {
                        Toast.makeText(requireContext(), R.string.profile_save_failed, Toast.LENGTH_SHORT).show()
                    }
                } finally {
                    if (isAdded) btnSave.isEnabled = true
                }
            }
        }
    }

    private fun showDatePicker(editDob: EditText) {
        val cal = Calendar.getInstance()
        val year = if (selectedDobYear > 0) selectedDobYear else cal.get(Calendar.YEAR) - 25
        val month = if (selectedDobMonth > 0) selectedDobMonth - 1 else cal.get(Calendar.MONTH)
        val day = if (selectedDobDay > 0) selectedDobDay else cal.get(Calendar.DAY_OF_MONTH)

        val picker = DatePickerDialog(requireContext(), { _, y, m, d ->
            selectedDobYear = y
            selectedDobMonth = m + 1
            selectedDobDay = d
            editDob.setText(String.format("%02d/%02d/%04d", d, m + 1, y))
        }, year, month, day)
        picker.datePicker.maxDate = System.currentTimeMillis()
        picker.show()
    }
}

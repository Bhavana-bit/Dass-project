package com.sleepalfa.sleepalfa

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

/**
 * Editable profile fields — navigated to from [ProfileFragment].
 */
class EditProfileFragment : Fragment(R.layout.fragment_edit_profile) {

    private val genderOptions = arrayOf("", "Male", "Female", "Other")

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val user = Firebase.auth.currentUser

        val editUsername = view.findViewById<EditText>(R.id.edit_username)
        val editAge = view.findViewById<EditText>(R.id.edit_age)
        val editWeight = view.findViewById<EditText>(R.id.edit_weight)
        val editHeight = view.findViewById<EditText>(R.id.edit_height)
        val spinnerGender = view.findViewById<Spinner>(R.id.spinner_gender)
        val btnSave = view.findViewById<Button>(R.id.btn_save_profile)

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
                    if (profile.age > 0) editAge.setText(profile.age.toString())
                    if (profile.weightKg > 0) editWeight.setText(profile.weightKg.toString())
                    if (profile.heightCm > 0) editHeight.setText(profile.heightCm.toString())
                    val idx = genderOptions.indexOf(profile.gender)
                    if (idx >= 0) spinnerGender.setSelection(idx)
                }
            } catch (_: Exception) { /* offline / no cache */ }
        }

        btnSave.setOnClickListener {
            val profile = FirestoreUserRepository.UserProfile(
                email = user?.email ?: "",
                username = editUsername.text.toString().trim(),
                age = editAge.text.toString().trim().toIntOrNull() ?: 0,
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
}

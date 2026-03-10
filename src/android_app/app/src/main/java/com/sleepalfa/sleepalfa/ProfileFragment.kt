package com.sleepalfa.sleepalfa

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.ktx.auth
import com.google.firebase.firestore.ktx.firestore
import com.google.firebase.ktx.Firebase
import com.sleepalfa.sleepalfa.data.FirestoreUserRepository
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Profile screen — shows user info and account actions.
 * Edit profile fields are in [EditProfileFragment].
 */
class ProfileFragment : Fragment() {

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.fragment_profile, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val user = Firebase.auth.currentUser

        val txtName = view.findViewById<TextView>(R.id.txt_profile_name)
        val txtEmail = view.findViewById<TextView>(R.id.txt_profile_email)

        txtName.text = user?.displayName?.takeIf { it.isNotBlank() }
            ?: user?.email?.substringBefore('@')
            ?: "User"
        txtEmail.text = user?.email ?: ""

        // Load saved username for display
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val profile = FirestoreUserRepository.loadProfile()
                if (profile != null && profile.username.isNotBlank() && isAdded) {
                    txtName.text = profile.username
                }
            } catch (_: Exception) { /* offline / no cache */ }
        }

        // Edit Profile → navigates to EditProfileFragment
        view.findViewById<View>(R.id.btn_edit_profile).setOnClickListener {
            findNavController().navigate(R.id.action_profile_to_edit_profile)
        }

        // Health Data extraction
        view.findViewById<View>(R.id.card_health_data).setOnClickListener {
            findNavController().navigate(R.id.action_profile_to_health_data)
        }

        // Change Password — in-app dialog
        view.findViewById<View>(R.id.btn_change_password).setOnClickListener {
            showChangePasswordDialog()
        }

        // Log Out
        view.findViewById<View>(R.id.btn_logout).setOnClickListener {
            Firebase.auth.signOut()
            startActivity(Intent(requireContext(), LoginActivity::class.java))
            requireActivity().finish()
        }

        // Delete Account — requires password re-authentication
        view.findViewById<View>(R.id.btn_delete_account).setOnClickListener {
            showDeleteAccountDialog()
        }
    }

    private fun showChangePasswordDialog() {
        val user = Firebase.auth.currentUser ?: return
        val email = user.email
        if (email.isNullOrBlank()) {
            Toast.makeText(requireContext(), R.string.error_no_email, Toast.LENGTH_SHORT).show()
            return
        }

        val dialogView = LayoutInflater.from(requireContext())
            .inflate(R.layout.dialog_change_password, null)
        val etOldPassword = dialogView.findViewById<EditText>(R.id.et_old_password)
        val etNewPassword = dialogView.findViewById<EditText>(R.id.et_new_password)
        val etConfirmPassword = dialogView.findViewById<EditText>(R.id.et_confirm_new_password)

        AlertDialog.Builder(requireContext())
            .setTitle(R.string.change_password)
            .setView(dialogView)
            .setPositiveButton(R.string.change_password) { _, _ ->
                val oldPw = etOldPassword.text.toString()
                val newPw = etNewPassword.text.toString()
                val confirmPw = etConfirmPassword.text.toString()

                if (oldPw.isBlank() || newPw.isBlank() || confirmPw.isBlank()) {
                    Toast.makeText(requireContext(), R.string.error_fields_required, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (newPw.length < 6) {
                    Toast.makeText(requireContext(), R.string.error_password_too_short, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (newPw != confirmPw) {
                    Toast.makeText(requireContext(), R.string.error_password_mismatch, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }

                performPasswordChange(email, oldPw, newPw)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun performPasswordChange(email: String, oldPassword: String, newPassword: String) {
        val user = Firebase.auth.currentUser ?: return
        val credential = EmailAuthProvider.getCredential(email, oldPassword)

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                user.reauthenticate(credential).await()
                user.updatePassword(newPassword).await()
                if (isAdded) {
                    Toast.makeText(requireContext(), R.string.password_changed_success, Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                if (isAdded) {
                    Toast.makeText(requireContext(), getString(R.string.password_change_failed, e.localizedMessage), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showDeleteAccountDialog() {
        val user = Firebase.auth.currentUser ?: return
        val email = user.email ?: return

        val input = EditText(requireContext()).apply {
            hint = getString(R.string.password)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setPadding(64, 32, 64, 16)
        }

        AlertDialog.Builder(requireContext())
            .setTitle(R.string.delete_account)
            .setMessage(R.string.delete_account_confirm)
            .setView(input)
            .setPositiveButton(R.string.delete_account) { _, _ ->
                val password = input.text.toString()
                if (password.isBlank()) {
                    Toast.makeText(requireContext(), R.string.error_password_required, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                performAccountDeletion(email, password)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun performAccountDeletion(email: String, password: String) {
        val user = Firebase.auth.currentUser ?: return
        val credential = EmailAuthProvider.getCredential(email, password)

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                // Re-authenticate
                user.reauthenticate(credential).await()

                // Delete Firestore user document
                val uid = user.uid
                try {
                    Firebase.firestore.collection("users").document(uid).delete().await()
                } catch (_: Exception) { /* best-effort; subcollection cleanup needs Cloud Functions */ }

                // Delete Firebase Auth account
                user.delete().await()

                if (isAdded) {
                    Toast.makeText(requireContext(), R.string.account_deleted, Toast.LENGTH_LONG).show()
                    startActivity(Intent(requireContext(), LoginActivity::class.java))
                    requireActivity().finish()
                }
            } catch (e: Exception) {
                if (isAdded) {
                    Toast.makeText(requireContext(), getString(R.string.delete_account_failed, e.localizedMessage), Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}

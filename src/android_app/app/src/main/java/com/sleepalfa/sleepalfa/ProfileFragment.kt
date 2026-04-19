package com.sleepalfa.sleepalfa

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.ktx.auth
import com.google.firebase.firestore.ktx.firestore
import com.google.firebase.ktx.Firebase
import com.sleepalfa.sleepalfa.bluetooth.BleGattManager
import com.sleepalfa.sleepalfa.data.CachedHealthRepository
import com.sleepalfa.sleepalfa.data.FirestoreHealthRepository
import com.sleepalfa.sleepalfa.data.FirestoreUserRepository
import com.sleepalfa.sleepalfa.extraction.models.SleepRecord
import com.sleepalfa.sleepalfa.analysis.SleepScoreCalculator
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Profile screen — shows user info and account actions.
 * Edit profile fields are in [EditProfileFragment].
 */
class ProfileFragment : Fragment() {

    private val bluetoothViewModel: BluetoothViewModel by activityViewModels()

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
        val txtAvatar = view.findViewById<TextView>(R.id.txt_avatar_initial)
        val txtMemberSince = view.findViewById<TextView>(R.id.txt_member_since)
        val txtNights = view.findViewById<TextView>(R.id.txt_stat_nights)
        val txtAvgScore = view.findViewById<TextView>(R.id.txt_stat_avg_score)

        // Device section views
        val layoutDeviceConnected = view.findViewById<View>(R.id.layout_device_connected)
        val txtDeviceName = view.findViewById<TextView>(R.id.txt_device_name)
        val txtDeviceStatus = view.findViewById<TextView>(R.id.txt_device_status)
        val txtLastSync = view.findViewById<TextView>(R.id.txt_last_sync)
        val btnDisconnect = view.findViewById<View>(R.id.btn_disconnect)
        val btnSyncNow = view.findViewById<View>(R.id.btn_sync_now)
        val btnAddDevice = view.findViewById<View>(R.id.btn_add_device)

        val displayName = user?.displayName?.takeIf { it.isNotBlank() }
            ?: user?.email?.substringBefore('@')
            ?: "User"
        txtName.text = displayName
        txtEmail.text = user?.email ?: ""
        txtAvatar.text = displayName.first().uppercase()

        // Member since from creation timestamp
        val creationMs = user?.metadata?.creationTimestamp
        if (creationMs != null && creationMs > 0) {
            val fmt = java.text.SimpleDateFormat("MMM yyyy", java.util.Locale.US)
            txtMemberSince.text = getString(R.string.profile_active_until)
        }

        // Stats — load real data from Firestore
        txtNights.text = getString(R.string.profile_nights_tracked, 0)
        txtAvgScore.text = getString(R.string.profile_avg_score, 0)
        loadSleepStats(txtNights, txtAvgScore)

        // Load saved username for display
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val profile = FirestoreUserRepository.loadProfile()
                if (profile != null && profile.username.isNotBlank() && isAdded) {
                    txtName.text = profile.username
                    txtAvatar.text = profile.username.first().uppercase()
                }
            } catch (_: Exception) { /* offline / no cache */ }
        }

        // ── Device section: observe BluetoothViewModel ──
        bluetoothViewModel.connectionState.observe(viewLifecycleOwner) { state ->
            val device = bluetoothViewModel.connectedDevice.value
            when (state) {
                BleGattManager.ConnectionState.CONNECTED -> {
                    layoutDeviceConnected.visibility = View.VISIBLE
                    // Hide "Add device" — we only support one device at a time
                    btnAddDevice.visibility = View.GONE
                    txtDeviceName.text = device?.name ?: getString(R.string.profile_device_name)
                    txtDeviceStatus.text = getString(R.string.profile_connected)
                    val lastSyncMs = com.sleepalfa.sleepalfa.util.SyncTimePrefs
                        .getLastSyncMs(requireContext())
                    val syncFmt = java.text.SimpleDateFormat("MMM d, h:mm a", java.util.Locale.US)
                    val syncStr = if (lastSyncMs > 0L) syncFmt.format(java.util.Date(lastSyncMs))
                                  else getString(R.string.home_synced_just_now)
                    txtLastSync.text = getString(R.string.profile_last_sync, syncStr)
                }
                BleGattManager.ConnectionState.CONNECTING,
                BleGattManager.ConnectionState.BONDING,
                BleGattManager.ConnectionState.DISCOVERING_SERVICES -> {
                    layoutDeviceConnected.visibility = View.VISIBLE
                    btnAddDevice.visibility = View.GONE
                    txtDeviceName.text = device?.name ?: getString(R.string.profile_device_name)
                    txtDeviceStatus.text = getString(R.string.connecting_to_device, device?.name ?: "")
                }
                else -> {
                    layoutDeviceConnected.visibility = View.GONE
                    btnAddDevice.visibility = View.VISIBLE
                }
            }
        }

        btnDisconnect.setOnClickListener {
            bluetoothViewModel.disconnect()
        }

        btnSyncNow.setOnClickListener {
            findNavController().navigate(R.id.action_profile_to_health_data)
        }

        btnAddDevice.setOnClickListener {
            findNavController().navigate(R.id.action_profile_to_scanner)
        }

        // ── Navigation: Account section ──
        view.findViewById<View>(R.id.btn_edit_profile).setOnClickListener {
            findNavController().navigate(R.id.action_profile_to_edit_profile)
        }

        view.findViewById<View>(R.id.btn_sleep_preferences).setOnClickListener {
            findNavController().navigate(R.id.action_profile_to_sleep_preferences)
        }

        // Privacy & Security (Change Password)
        view.findViewById<View>(R.id.btn_change_password).setOnClickListener {
            showChangePasswordDialog()
        }

        // ── Navigation: Data & Privacy ──
        view.findViewById<View>(R.id.card_health_data).setOnClickListener {
            findNavController().navigate(R.id.action_profile_to_health_data)
        }

        // Delete All Data (data only, keeps account)
        view.findViewById<View>(R.id.btn_delete_account).setOnClickListener {
            showDeleteDataDialog()
        }

        // Delete Account (permanent)
        view.findViewById<View>(R.id.btn_delete_account_permanent).setOnClickListener {
            showDeleteAccountDialog()
        }

        // Log Out
        view.findViewById<View>(R.id.btn_logout).setOnClickListener {
            showLogoutDialog()
        }

        // Data Privacy Settings → health data screen
        view.findViewById<View>(R.id.btn_data_privacy).setOnClickListener {
            findNavController().navigate(R.id.action_profile_to_health_data)
        }

        // Terms & Privacy → open in browser
        view.findViewById<View>(R.id.btn_terms_privacy).setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://sleepalfa.com")))
        }
    }

    private fun loadSleepStats(txtNights: TextView, txtAvgScore: TextView) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                // Fetch all sleep records (use a very large window to get everything)
                val allMaps = FirestoreHealthRepository.getRecentSleepRecords(999_999)
                Log.d("ProfileFragment", "getRecentSleepRecords: ${allMaps.size} records")
                if (allMaps.isEmpty() || !isAdded) return@launch

                val nightsTracked = allMaps.size
                txtNights.text = getString(R.string.profile_nights_tracked, nightsTracked)

                // Convert maps to SleepRecord objects for score calculation
                val records = allMaps.mapNotNull { m -> mapToSleepRecord(m) }
                if (records.isEmpty()) return@launch

                // Compute average sleep score across all nights
                var totalScore = 0
                var scored = 0
                for (i in records.indices) {
                    val current = records[i]
                    val history = records.filterNot { it === current }
                    val result = SleepScoreCalculator.calculate(current, history)
                    totalScore += result.totalScore
                    scored++
                }
                if (scored > 0 && isAdded) {
                    txtAvgScore.text = getString(R.string.profile_avg_score, totalScore / scored)
                }
            } catch (_: Exception) { /* offline / no data */ }
        }
    }

    private fun mapToSleepRecord(m: Map<String, Any?>): SleepRecord? {
        return try {
            SleepRecord(
                recordId = m["recordId"] as? String ?: "",
                collectionTime = m["startTime"] as? String ?: "",
                userId = m["userId"] as? String ?: "",
                deviceMac = m["deviceMac"] as? String ?: "",
                deviceModel = m["deviceModel"] as? String ?: "",
                startTime = m["startTime"] as? String ?: return null,
                endTime = m["endTime"] as? String ?: "",
                sleepDurationMinutes = (m["sleepDurationMinutes"] as? Number)?.toInt() ?: 0,
                deepSleepMinutes = (m["deepSleepMinutes"] as? Number)?.toInt() ?: 0,
                deepSleepCount = (m["deepSleepCount"] as? Number)?.toInt() ?: 0,
                lightSleepMinutes = (m["lightSleepMinutes"] as? Number)?.toInt() ?: 0,
                lightSleepCount = (m["lightSleepCount"] as? Number)?.toInt() ?: 0,
                wakeMinutes = (m["wakeMinutes"] as? Number)?.toInt() ?: 0,
                wakeCount = (m["wakeCount"] as? Number)?.toInt() ?: 0,
                remMinutes = (m["remMinutes"] as? Number)?.toInt() ?: 0,
                phases = emptyList()
            )
        } catch (_: Exception) { null }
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

    /**
     * Delete All Data — requires typing "DELETE" to confirm.
     * Deletes Firestore user data only, keeps the account alive.
     */
    private fun showDeleteDataDialog() {
        val editText = EditText(requireContext()).apply {
            hint = getString(R.string.profile_delete_data_type_hint)
            setPadding(48, 32, 48, 16)
        }

        AlertDialog.Builder(requireContext())
            .setTitle(R.string.profile_delete_data_title)
            .setMessage(R.string.profile_delete_data_message)
            .setView(editText)
            .setPositiveButton(R.string.profile_delete_data_confirm) { _, _ ->
                if (editText.text.toString().trim() == "DELETE") {
                    performDataDeletion()
                } else {
                    Toast.makeText(requireContext(), "Type DELETE to confirm", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun performDataDeletion() {
        val uid = Firebase.auth.currentUser?.uid ?: return

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                Firebase.firestore.collection("users").document(uid).delete().await()
                if (isAdded) {
                    Toast.makeText(requireContext(), R.string.profile_data_deleted, Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                if (isAdded) {
                    Toast.makeText(requireContext(), getString(R.string.profile_data_delete_failed, e.localizedMessage), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /**
     * Delete Account — permanently deletes account and all data.
     * Requires password re-authentication.
     */
    private fun showDeleteAccountDialog() {
        val user = Firebase.auth.currentUser ?: return
        val email = user.email ?: return

        val dialogView = LayoutInflater.from(requireContext())
            .inflate(R.layout.dialog_delete_account, null)
        val etPassword = dialogView.findViewById<EditText>(R.id.et_delete_password)

        AlertDialog.Builder(requireContext())
            .setTitle(R.string.delete_account_title)
            .setView(dialogView)
            .setPositiveButton(R.string.delete_confirm) { _, _ ->
                val password = etPassword.text.toString()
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
                user.reauthenticate(credential).await()

                // Delete Firestore user document (best-effort)
                val uid = user.uid
                try {
                    Firebase.firestore.collection("users").document(uid).delete().await()
                } catch (_: Exception) { }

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

    /** Log Out with confirmation dialog. */
    private fun showLogoutDialog() {
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.profile_logout_title)
            .setMessage(R.string.profile_logout_message)
            .setPositiveButton(R.string.log_out) { _, _ ->
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                    try { CachedHealthRepository.clearAll() } catch (_: Exception) {}
                }
                Firebase.auth.signOut()
                startActivity(Intent(requireContext(), LoginActivity::class.java))
                requireActivity().finish()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}

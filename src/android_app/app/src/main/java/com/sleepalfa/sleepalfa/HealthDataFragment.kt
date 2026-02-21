package com.sleepalfa.sleepalfa

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.sleepalfa.sleepalfa.extraction.DataExtractionManager
import com.sleepalfa.sleepalfa.extraction.DataExtractionResult
import com.sleepalfa.sleepalfa.extraction.ExtractionQuery
import com.sleepalfa.sleepalfa.extraction.models.HealthRecord
import com.sleepalfa.sleepalfa.extraction.sleepring.SleepRingCredentialManager
import com.sleepalfa.sleepalfa.extraction.sleepring.SleepRingDataExtractor
import kotlinx.coroutines.launch

/**
 * Displays health data fetched from the Yucheng Sleep Ring cloud API.
 * Migrated from [HealthDataActivity] into a Fragment for drawer navigation.
 */
class HealthDataFragment : Fragment(R.layout.fragment_health_data) {

    private lateinit var credentialManager: SleepRingCredentialManager
    private var extractionManager: DataExtractionManager? = null

    // ── Views ──────────────────────────────────────────
    private lateinit var txtSubtitle: TextView
    private lateinit var progress: ProgressBar
    private lateinit var txtError: TextView
    private lateinit var rvRecords: RecyclerView
    private lateinit var btnRefresh: Button
    private lateinit var btnChangeCredentials: Button
    private lateinit var recordAdapter: HealthRecordAdapter

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        credentialManager = SleepRingCredentialManager(requireContext())

        // Bind views
        txtSubtitle = view.findViewById(R.id.txtHealthSubtitle)
        progress = view.findViewById(R.id.progressHealth)
        txtError = view.findViewById(R.id.txtHealthError)
        rvRecords = view.findViewById(R.id.rvHealthRecords)
        btnRefresh = view.findViewById(R.id.btnRefresh)
        btnChangeCredentials = view.findViewById(R.id.btnChangeCredentials)

        recordAdapter = HealthRecordAdapter()
        rvRecords.layoutManager = LinearLayoutManager(requireContext())
        rvRecords.adapter = recordAdapter

        btnRefresh.setOnClickListener { syncData() }
        btnChangeCredentials.setOnClickListener { showCredentialsDialog(forceShow = true) }

        // If credentials exist, start syncing; otherwise prompt
        if (credentialManager.hasCredentials()) {
            initExtractor()
            syncData()
        } else {
            showCredentialsDialog(forceShow = false)
        }
    }

    // ── Credential dialog ──────────────────────────────

    private fun showCredentialsDialog(forceShow: Boolean) {
        val dialogView = LayoutInflater.from(requireContext())
            .inflate(R.layout.dialog_sleep_ring_credentials, null)

        val inputKey = dialogView.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.inputAccessKey)
        val inputSecret = dialogView.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.inputAccessSecret)

        if (forceShow) {
            inputKey.setText(credentialManager.getAccessKey() ?: "")
            inputSecret.setText(credentialManager.getAccessSecret() ?: "")
        }

        AlertDialog.Builder(requireContext())
            .setTitle(R.string.credentials_dialog_title)
            .setView(dialogView)
            .setCancelable(forceShow)
            .setPositiveButton(R.string.save) { _, _ ->
                val key = inputKey.text?.toString()?.trim().orEmpty()
                val secret = inputSecret.text?.toString()?.trim().orEmpty()

                if (key.isBlank() || secret.isBlank()) {
                    Toast.makeText(requireContext(), R.string.credentials_empty_warning, Toast.LENGTH_SHORT).show()
                    if (!forceShow) showCredentialsDialog(forceShow = false)
                    return@setPositiveButton
                }

                credentialManager.saveCredentials(key, secret)
                Toast.makeText(requireContext(), R.string.credentials_saved, Toast.LENGTH_SHORT).show()
                initExtractor()
                syncData()
            }
            .setNegativeButton(R.string.cancel) { dialog, _ ->
                dialog.dismiss()
                // If no credentials, just leave the fragment showing error state
            }
            .show()
    }

    // ── Extraction manager setup ───────────────────────

    private fun initExtractor() {
        val config = credentialManager.buildConfig() ?: return
        val extractor = SleepRingDataExtractor(config)
        extractionManager = DataExtractionManager().also { it.register(extractor) }
    }

    // ── Data sync ─────────────────────────────────────

    private fun syncData() {
        val manager = extractionManager
        if (manager == null) {
            showCredentialsDialog(forceShow = false)
            return
        }

        showLoading()

        viewLifecycleOwner.lifecycleScope.launch {
            val authResults = manager.authenticateAll()
            val authFailed = authResults.values.filterIsInstance<DataExtractionResult.Error>()
            if (authFailed.isNotEmpty()) {
                showError("Authentication failed: ${authFailed.first().message}")
                return@launch
            }

            val results = manager.extractAll(ExtractionQuery())
            val allRecords = mutableListOf<HealthRecord>()
            val errors = mutableListOf<String>()

            for ((id, result) in results) {
                when (result) {
                    is DataExtractionResult.Success -> allRecords.addAll(result.data)
                    is DataExtractionResult.Error -> errors.add("$id: ${result.message}")
                }
            }

            if (!isAdded) return@launch

            requireActivity().runOnUiThread {
                if (allRecords.isEmpty() && errors.isNotEmpty()) {
                    showError(errors.joinToString("\n"))
                } else if (allRecords.isEmpty()) {
                    showError(getString(R.string.no_health_data))
                } else {
                    showRecords(allRecords.sortedByDescending { it.collectionTime })
                    if (errors.isNotEmpty()) {
                        Toast.makeText(
                            requireContext(),
                            "Some metrics could not be fetched",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        }
    }

    // ── UI state helpers ──────────────────────────────

    private fun showLoading() {
        progress.visibility = View.VISIBLE
        txtError.visibility = View.GONE
        rvRecords.visibility = View.GONE
        btnRefresh.isEnabled = false
        txtSubtitle.text = getString(R.string.syncing_data)
    }

    private fun showError(message: String) {
        if (!isAdded) return
        requireActivity().runOnUiThread {
            progress.visibility = View.GONE
            txtError.visibility = View.VISIBLE
            txtError.text = message
            rvRecords.visibility = View.GONE
            btnRefresh.isEnabled = true
            txtSubtitle.text = getString(R.string.sync_failed)
        }
    }

    private fun showRecords(records: List<HealthRecord>) {
        progress.visibility = View.GONE
        txtError.visibility = View.GONE
        rvRecords.visibility = View.VISIBLE
        btnRefresh.isEnabled = true
        recordAdapter.submitList(records)
        txtSubtitle.text = getString(R.string.records_count, records.size)
    }
}

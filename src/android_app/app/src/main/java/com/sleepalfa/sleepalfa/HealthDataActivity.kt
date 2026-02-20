package com.sleepalfa.sleepalfa

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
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
 *
 * On first launch (or when no credentials are stored) the user is prompted
 * to enter their Yucheng accessKey and accessSecret.  Credentials are stored
 * securely via [SleepRingCredentialManager] and reused across sessions.
 */
class HealthDataActivity : AppCompatActivity() {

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

    // ── Lifecycle ──────────────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_health_data)

        credentialManager = SleepRingCredentialManager(this)

        // Bind views
        txtSubtitle = findViewById(R.id.txtHealthSubtitle)
        progress = findViewById(R.id.progressHealth)
        txtError = findViewById(R.id.txtHealthError)
        rvRecords = findViewById(R.id.rvHealthRecords)
        btnRefresh = findViewById(R.id.btnRefresh)
        btnChangeCredentials = findViewById(R.id.btnChangeCredentials)

        recordAdapter = HealthRecordAdapter()
        rvRecords.layoutManager = LinearLayoutManager(this)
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

    /**
     * Show a dialog prompting the user for Yucheng API credentials.
     *
     * @param forceShow when `true` the dialog is shown even when credentials already exist
     *                  (used for the "change credentials" flow).
     */
    private fun showCredentialsDialog(forceShow: Boolean) {
        val dialogView = LayoutInflater.from(this)
            .inflate(R.layout.dialog_sleep_ring_credentials, null)

        val inputKey = dialogView.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.inputAccessKey)
        val inputSecret = dialogView.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.inputAccessSecret)

        // Pre-fill if updating
        if (forceShow) {
            inputKey.setText(credentialManager.getAccessKey() ?: "")
            inputSecret.setText(credentialManager.getAccessSecret() ?: "")
        }

        AlertDialog.Builder(this)
            .setTitle(R.string.credentials_dialog_title)
            .setView(dialogView)
            .setCancelable(forceShow) // first time: must enter creds
            .setPositiveButton(R.string.save) { _, _ ->
                val key = inputKey.text?.toString()?.trim().orEmpty()
                val secret = inputSecret.text?.toString()?.trim().orEmpty()

                if (key.isBlank() || secret.isBlank()) {
                    Toast.makeText(this, R.string.credentials_empty_warning, Toast.LENGTH_SHORT).show()
                    if (!forceShow) showCredentialsDialog(forceShow = false)
                    return@setPositiveButton
                }

                credentialManager.saveCredentials(key, secret)
                Toast.makeText(this, R.string.credentials_saved, Toast.LENGTH_SHORT).show()
                initExtractor()
                syncData()
            }
            .setNegativeButton(R.string.cancel) { dialog, _ ->
                dialog.dismiss()
                if (!forceShow && !credentialManager.hasCredentials()) {
                    // No credentials at all — can't proceed
                    finish()
                }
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

        lifecycleScope.launch {
            // 1. Authenticate
            val authResults = manager.authenticateAll()
            val authFailed = authResults.values.filterIsInstance<DataExtractionResult.Error>()
            if (authFailed.isNotEmpty()) {
                showError("Authentication failed: ${authFailed.first().message}")
                return@launch
            }

            // 2. Extract (all supported metrics, last 30 days)
            val results = manager.extractAll(ExtractionQuery())
            val allRecords = mutableListOf<HealthRecord>()
            val errors = mutableListOf<String>()

            for ((id, result) in results) {
                when (result) {
                    is DataExtractionResult.Success -> allRecords.addAll(result.data)
                    is DataExtractionResult.Error -> errors.add("$id: ${result.message}")
                }
            }

            runOnUiThread {
                if (allRecords.isEmpty() && errors.isNotEmpty()) {
                    showError(errors.joinToString("\n"))
                } else if (allRecords.isEmpty()) {
                    showError(getString(R.string.no_health_data))
                } else {
                    showRecords(allRecords.sortedByDescending { it.collectionTime })
                    if (errors.isNotEmpty()) {
                        // Partial success — show a toast about the failures
                        Toast.makeText(
                            this@HealthDataActivity,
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
        runOnUiThread {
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

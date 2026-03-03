package com.sleepalfa.sleepalfa

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import com.sleepalfa.sleepalfa.extraction.sleepring.RingBleDataExtractor
import com.sleepalfa.sleepalfa.util.ConnectionPreflight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Fragment version of the ring BLE data extraction screen.
 * Used inside the drawer-navigation flow.
 *
 * Replaces the old cloud-based Yucheng API credential flow entirely.
 */
class HealthDataFragment : Fragment(R.layout.fragment_health_data) {

    private val bluetoothViewModel: BluetoothViewModel by activityViewModels()
    private lateinit var extractor: RingBleDataExtractor

    // ── Views ──────────────────────────────────────────
    private lateinit var txtSubtitle: TextView
    private lateinit var progress: ProgressBar
    private lateinit var txtError: TextView
    private lateinit var scrollPreview: ScrollView
    private lateinit var txtJsonPreview: TextView
    private lateinit var btnFetch: Button
    private lateinit var btnShare: Button

    private var lastExportFile: File? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        extractor = RingBleDataExtractor(requireContext().applicationContext)
        extractor.initSdk()

        // Bind views
        txtSubtitle    = view.findViewById(R.id.txtHealthSubtitle)
        progress       = view.findViewById(R.id.progressHealth)
        txtError       = view.findViewById(R.id.txtHealthError)
        scrollPreview  = view.findViewById(R.id.scrollJsonPreview)
        txtJsonPreview = view.findViewById(R.id.txtJsonPreview)
        btnFetch       = view.findViewById(R.id.btnFetch)
        btnShare       = view.findViewById(R.id.btnShare)

        btnFetch.setOnClickListener { fetchRingData() }
        btnShare.setOnClickListener { shareLastExport() }

        btnShare.isEnabled = false
        scrollPreview.visibility = View.GONE

        // ── Reactively reflect connection state on the Fetch button ───
        bluetoothViewModel.connectionState.observe(viewLifecycleOwner) { state ->
            val connected =
                state == com.sleepalfa.sleepalfa.bluetooth.BleGattManager.ConnectionState.CONNECTED
            // Only override if we're not mid-fetch (showLoading disables it too)
            if (progress.visibility != View.VISIBLE) {
                btnFetch.isEnabled = connected
            }
            btnFetch.alpha = if (connected) 1.0f else 0.5f
        }
    }

    // ── Data fetch ─────────────────────────────────────

    private fun fetchRingData() {
        // ── Pre-flight: ensure the ring is connected ──────────────
        if (!ConnectionPreflight.requireConnectedRing(
                this, bluetoothViewModel.connectionState.value
            )
        ) return

        showLoading()

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val json = extractor.extractAllHistoryAsJson()

                val exportDir = File(requireContext().cacheDir, "ring_exports").also { it.mkdirs() }
                val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val file = File(exportDir, "ring_data_$timestamp.json")
                withContext(Dispatchers.IO) { file.writeText(json) }
                lastExportFile = file

                if (isAdded) {
                    requireActivity().runOnUiThread { showJsonPreview(json) }
                }
            } catch (e: Exception) {
                if (isAdded) {
                    requireActivity().runOnUiThread {
                        showError(e.message ?: "Unknown error during extraction")
                    }
                }
            }
        }
    }

    // ── Share ──────────────────────────────────────────

    private fun shareLastExport() {
        val file = lastExportFile
        if (file == null || !file.exists()) {
            Toast.makeText(requireContext(), R.string.no_export_to_share, Toast.LENGTH_SHORT).show()
            return
        }

        val uri = FileProvider.getUriForFile(
            requireContext(),
            "${requireContext().applicationInfo.packageName}.fileprovider",
            file
        )

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Ring Health Data Export")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        startActivity(Intent.createChooser(shareIntent, getString(R.string.share_ring_data)))
    }

    // ── UI state helpers ──────────────────────────────

    private fun showLoading() {
        progress.visibility = View.VISIBLE
        txtError.visibility = View.GONE
        scrollPreview.visibility = View.GONE
        btnFetch.isEnabled = false
        btnShare.isEnabled = false
        txtSubtitle.text = getString(R.string.fetching_ring_data)
    }

    private fun showError(message: String) {
        progress.visibility = View.GONE
        txtError.visibility = View.VISIBLE
        txtError.text = message
        scrollPreview.visibility = View.GONE
        btnFetch.isEnabled = true
        btnShare.isEnabled = lastExportFile?.exists() == true
        txtSubtitle.text = getString(R.string.fetch_failed)
    }

    private fun showJsonPreview(json: String) {
        progress.visibility = View.GONE
        txtError.visibility = View.GONE
        scrollPreview.visibility = View.VISIBLE
        txtJsonPreview.text = if (json.length > 8192) json.take(8192) + "\n… (truncated)" else json
        btnFetch.isEnabled = true
        btnShare.isEnabled = true
        txtSubtitle.text = getString(R.string.fetch_success)
    }
}

package com.sleepalfa.sleepalfa

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import com.sleepalfa.sleepalfa.extraction.models.HealthRecord
import com.sleepalfa.sleepalfa.extraction.sleepring.RingBleDataExtractor
import com.sleepalfa.sleepalfa.util.ConnectionPreflight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HealthDataFragment : Fragment(R.layout.fragment_health_data) {

    private val bluetoothViewModel: BluetoothViewModel by activityViewModels()
    private lateinit var extractor: RingBleDataExtractor

    // ── Views ──────────────────────────────────────────
    private lateinit var txtSubtitle: TextView
    private lateinit var scrollLog: ScrollView
    private lateinit var txtLog: TextView
    private lateinit var btnFetch: Button
    private lateinit var btnShare: Button

    private var lastExportFile: File? = null
    private var lastExtractedRecords: List<HealthRecord> = emptyList()
    private var isFetching = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        extractor = RingBleDataExtractor(requireContext().applicationContext)

        txtSubtitle = view.findViewById(R.id.txtHealthSubtitle)
        scrollLog   = view.findViewById(R.id.scrollLog)
        txtLog      = view.findViewById(R.id.txtLog)
        btnFetch    = view.findViewById(R.id.btnFetch)
        btnShare    = view.findViewById(R.id.btnShare)

        btnFetch.setOnClickListener { fetchRingData() }
        btnShare.setOnClickListener { shareLastExport() }

        btnShare.isEnabled = false
        appendLog("Ready. Tap Fetch to begin.")

        bluetoothViewModel.connectionState.observe(viewLifecycleOwner) { state ->
            val connected =
                state == com.sleepalfa.sleepalfa.bluetooth.BleGattManager.ConnectionState.CONNECTED
            if (!isFetching) {
                btnFetch.isEnabled = connected
            }
            btnFetch.alpha = if (connected) 1.0f else 0.5f
        }
    }

    // ── Logging helper ─────────────────────────────────

    private fun appendLog(line: String) {
        if (!isAdded) return
        requireActivity().runOnUiThread {
            txtLog.append(line + "\n")
            scrollLog.post { scrollLog.fullScroll(ScrollView.FOCUS_DOWN) }
        }
    }

    // ── Data fetch ─────────────────────────────────────

    private fun fetchRingData() {
        if (!ConnectionPreflight.requireConnectedRing(
                this, bluetoothViewModel.connectionState.value
            )
        ) return

        // Reset log area
        txtLog.text = ""
        isFetching = true
        btnFetch.isEnabled = false
        btnShare.isEnabled = false
        txtSubtitle.text = getString(R.string.fetching_ring_data)

        appendLog("Pre-flight passed — ring connected via BleGattManager.")
        appendLog("Initialising SDK …")
        extractor.initSdk()

        extractor.onLogMessage = { line -> appendLog(line) }

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val (json, records) = extractor.extractAllHistory()
                lastExtractedRecords = records

                val exportDir = File(requireContext().cacheDir, "ring_exports").also { it.mkdirs() }
                val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val file = File(exportDir, "ring_data_$timestamp.json")
                withContext(Dispatchers.IO) { file.writeText(json) }
                lastExportFile = file

                if (isAdded) {
                    requireActivity().runOnUiThread {
                        txtLog.text = if (json.length > 16384) json.take(16384) + "\n… (truncated)" else json
                        scrollLog.post { scrollLog.scrollTo(0, 0) }
                        isFetching = false
                        btnFetch.isEnabled = true
                        btnShare.isEnabled = true
                        txtSubtitle.text = getString(R.string.fetch_success)
                    }
                }
            } catch (e: Exception) {
                if (isAdded) {
                    requireActivity().runOnUiThread {
                        appendLog("\n✖ FATAL: ${e.javaClass.simpleName}: ${e.message}")
                        isFetching = false
                        btnFetch.isEnabled = true
                        btnShare.isEnabled = lastExportFile?.exists() == true
                        txtSubtitle.text = getString(R.string.fetch_failed)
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
}

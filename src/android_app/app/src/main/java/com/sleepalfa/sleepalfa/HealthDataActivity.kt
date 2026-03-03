package com.sleepalfa.sleepalfa

import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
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
 * Fetches all health history data from the connected ring over Bluetooth,
 * displays a raw JSON preview, and offers to share the file via the
 * standard Android share sheet.
 *
 * Replaces the old cloud-based Yucheng API credential flow entirely.
 */
class HealthDataActivity : AppCompatActivity() {

    private lateinit var extractor: RingBleDataExtractor

    // ── Views ──────────────────────────────────────────
    private lateinit var txtSubtitle: TextView
    private lateinit var progress: ProgressBar
    private lateinit var txtError: TextView
    private lateinit var scrollPreview: ScrollView
    private lateinit var txtJsonPreview: TextView
    private lateinit var btnFetch: Button
    private lateinit var btnShare: Button

    /** The last exported JSON file, kept around for sharing. */
    private var lastExportFile: File? = null

    // ── Lifecycle ──────────────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_health_data)

        extractor = RingBleDataExtractor(applicationContext)
        extractor.initSdk()

        // Bind views
        txtSubtitle    = findViewById(R.id.txtHealthSubtitle)
        progress       = findViewById(R.id.progressHealth)
        txtError       = findViewById(R.id.txtHealthError)
        scrollPreview  = findViewById(R.id.scrollJsonPreview)
        txtJsonPreview = findViewById(R.id.txtJsonPreview)
        btnFetch       = findViewById(R.id.btnFetch)
        btnShare       = findViewById(R.id.btnShare)

        btnFetch.setOnClickListener { fetchRingData() }
        btnShare.setOnClickListener { shareLastExport() }

        // Initial state
        btnShare.isEnabled = false
        scrollPreview.visibility = View.GONE
    }

    // ── Data fetch ─────────────────────────────────────

    private fun fetchRingData() {
        // ── Pre-flight: ensure a BLE device is connected ──────────
        val btManager = getSystemService(BLUETOOTH_SERVICE) as? BluetoothManager
        @Suppress("MissingPermission")
        val hasConnectedGattDevice = try {
            btManager?.getConnectedDevices(BluetoothProfile.GATT)?.isNotEmpty() == true
        } catch (_: SecurityException) { false }

        if (!ConnectionPreflight.requireConnectedRing(
                context = this,
                isConnected = hasConnectedGattDevice
            )
        ) return

        showLoading()

        lifecycleScope.launch {
            try {
                val json = extractor.extractAllHistoryAsJson()

                // Write to cache file
                val exportDir = File(cacheDir, "ring_exports").also { it.mkdirs() }
                val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val file = File(exportDir, "ring_data_$timestamp.json")
                withContext(Dispatchers.IO) { file.writeText(json) }
                lastExportFile = file

                runOnUiThread { showJsonPreview(json) }
            } catch (e: Exception) {
                runOnUiThread { showError(e.message ?: "Unknown error during extraction") }
            }
        }
    }

    // ── Share ──────────────────────────────────────────

    private fun shareLastExport() {
        val file = lastExportFile
        if (file == null || !file.exists()) {
            Toast.makeText(this, R.string.no_export_to_share, Toast.LENGTH_SHORT).show()
            return
        }

        val uri = FileProvider.getUriForFile(
            this,
            "${packageName}.fileprovider",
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
        // Show a truncated preview (first 8 KB) to avoid OOM on huge payloads
        txtJsonPreview.text = if (json.length > 8192) json.take(8192) + "\n… (truncated)" else json
        btnFetch.isEnabled = true
        btnShare.isEnabled = true
        txtSubtitle.text = getString(R.string.fetch_success)
    }
}

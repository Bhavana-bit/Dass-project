package com.sleepalfa.sleepalfa

import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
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

class HealthDataActivity : AppCompatActivity() {

    private lateinit var extractor: RingBleDataExtractor

    // ── Views ──────────────────────────────────────────
    private lateinit var txtSubtitle: TextView
    private lateinit var scrollLog: ScrollView
    private lateinit var txtLog: TextView
    private lateinit var btnFetch: Button
    private lateinit var btnShare: Button

    private var lastExportFile: File? = null
    private var lastExtractedRecords: List<HealthRecord> = emptyList()

    // ── Lifecycle ──────────────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_health_data)

        extractor = RingBleDataExtractor(applicationContext)

        txtSubtitle = findViewById(R.id.txtHealthSubtitle)
        scrollLog   = findViewById(R.id.scrollLog)
        txtLog      = findViewById(R.id.txtLog)
        btnFetch    = findViewById(R.id.btnFetch)
        btnShare    = findViewById(R.id.btnShare)

        btnFetch.setOnClickListener { fetchRingData() }
        btnShare.setOnClickListener { shareLastExport() }

        btnShare.isEnabled = false
        appendLog("Ready. Tap Fetch to begin.")
    }

    // ── Logging helper ─────────────────────────────────

    private fun appendLog(line: String) {
        runOnUiThread {
            txtLog.append(line + "\n")
            scrollLog.post { scrollLog.fullScroll(ScrollView.FOCUS_DOWN) }
        }
    }

    // ── Data fetch ─────────────────────────────────────

    private fun fetchRingData() {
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

        // Reset log area
        txtLog.text = ""
        btnFetch.isEnabled = false
        btnShare.isEnabled = false
        txtSubtitle.text = getString(R.string.fetching_ring_data)

        appendLog("Pre-flight passed — BLE device connected.")

        // Determine the MAC of the connected ring for the SDK connection
        @Suppress("MissingPermission")
        val connectedMac = try {
            btManager?.getConnectedDevices(BluetoothProfile.GATT)
                ?.firstOrNull()?.address
        } catch (_: SecurityException) { null }

        if (connectedMac.isNullOrBlank()) {
            appendLog("✖ Cannot determine device MAC address.")
            btnFetch.isEnabled = true
            txtSubtitle.text = getString(R.string.fetch_failed)
            return
        }
        extractor.deviceMac = connectedMac
        appendLog("Device MAC: $connectedMac")
        appendLog("Initialising SDK + connecting …")

        // Wire live log callback
        extractor.onLogMessage = { line -> appendLog(line) }

        lifecycleScope.launch {
            try {
                val (json, records) = extractor.extractAllHistory()
                lastExtractedRecords = records

                val exportDir = File(cacheDir, "ring_exports").also { it.mkdirs() }
                val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val file = File(exportDir, "ring_data_$timestamp.json")
                withContext(Dispatchers.IO) { file.writeText(json) }
                lastExportFile = file

                runOnUiThread {
                    // Replace log with raw JSON
                    txtLog.text = if (json.length > 16384) json.take(16384) + "\n… (truncated)" else json
                    scrollLog.post { scrollLog.scrollTo(0, 0) }
                    btnFetch.isEnabled = true
                    btnShare.isEnabled = true
                    txtSubtitle.text = getString(R.string.fetch_success)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    appendLog("\n✖ FATAL: ${e.javaClass.simpleName}: ${e.message}")
                    btnFetch.isEnabled = true
                    btnShare.isEnabled = lastExportFile?.exists() == true
                    txtSubtitle.text = getString(R.string.fetch_failed)
                }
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
}

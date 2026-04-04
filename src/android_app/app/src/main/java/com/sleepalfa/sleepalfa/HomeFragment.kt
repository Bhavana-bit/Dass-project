package com.sleepalfa.sleepalfa

import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.sleepalfa.sleepalfa.data.FirestoreHealthRepository
import com.sleepalfa.sleepalfa.extraction.models.HealthRecord
import com.sleepalfa.sleepalfa.extraction.sleepring.RingBleDataExtractor
import com.sleepalfa.sleepalfa.util.ConnectionPreflight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Home / Dashboard screen.
 * Loads the latest health metrics from Firestore and displays them.
 * Supports pull-to-refresh which triggers a manual BLE data extraction.
 */
class HomeFragment : Fragment(R.layout.fragment_home) {

    private val bluetoothViewModel: BluetoothViewModel by activityViewModels()
    private var isSyncing = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val swipeRefresh = view.findViewById<SwipeRefreshLayout>(R.id.swipe_refresh)

        // Load dashboard data from Firestore
        loadDashboardData(view)

        // Pull-to-refresh → triggers BLE data extraction (same as HealthDataFragment)
        swipeRefresh.setOnRefreshListener {
            performManualSync(view, swipeRefresh)
        }
    }

    override fun onResume() {
        super.onResume()
        // Refresh data when returning to this fragment (e.g. after a sync from HealthDataFragment)
        view?.let { loadDashboardData(it) }
    }

    // ── Load latest metrics from Firestore ──────────────────

    private fun loadDashboardData(view: View) {
        viewLifecycleOwner.lifecycleScope.launch {
            if (!isAdded) return@launch
            val dash = getString(R.string.dash_value)

            // ── Heart Rate ──
            try {
                val hrData = FirestoreHealthRepository.getLatestRecord("HEART_RATE")
                val hr = (hrData?.get("heartRate") as? Number)?.toInt()
                view.findViewById<TextView>(R.id.txt_heart_rate).text =
                    hr?.toString() ?: dash

                // Show the date when the health data was collected
                val metricsTime = hrData?.get("collectionTime") as? String
                view.findViewById<TextView>(R.id.txt_metrics_sync_date).text =
                    formatSyncDate(metricsTime) ?: dash
            } catch (_: Exception) { /* leave default */ }

            // ── Blood Pressure ──
            try {
                val bpData = FirestoreHealthRepository.getLatestRecord("BLOOD_PRESSURE")
                val sys = (bpData?.get("systolic") as? Number)?.toInt()
                val dia = (bpData?.get("diastolic") as? Number)?.toInt()
                view.findViewById<TextView>(R.id.txt_blood_pressure).text =
                    if (sys != null && dia != null) "$sys/$dia" else dash
            } catch (_: Exception) { /* leave default */ }

            // ── SpO2 ──
            try {
                val spo2Data = FirestoreHealthRepository.getLatestRecord("BLOOD_OXYGEN")
                val spo2 = (spo2Data?.get("spo2") as? Number)?.toInt()
                view.findViewById<TextView>(R.id.txt_spo2).text =
                    spo2?.toString() ?: dash
            } catch (_: Exception) { /* leave default */ }

            // ── Stress (derived from HRV) ──
            try {
                val hrvData = FirestoreHealthRepository.getLatestRecord("HRV")
                val hrvMs = (hrvData?.get("hrv") as? Number)?.toInt()
                view.findViewById<TextView>(R.id.txt_stress).text = when {
                    hrvMs == null -> dash
                    hrvMs <= 30 -> getString(R.string.stress_high)
                    hrvMs <= 50 -> getString(R.string.stress_moderate)
                    hrvMs <= 70 -> getString(R.string.stress_low)
                    else -> getString(R.string.stress_very_low)
                }
            } catch (_: Exception) { /* leave default */ }

            // ── Steps (sum of latest day's sport records) ──
            try {
                val sportRecords = FirestoreHealthRepository.getLatestDaySportRecords()
                val totalSteps = sportRecords.sumOf {
                    (it["steps"] as? Number)?.toInt() ?: 0
                }
                view.findViewById<TextView>(R.id.txt_steps).text =
                    if (totalSteps > 0) totalSteps.toString() else dash
            } catch (_: Exception) { /* leave default */ }

            // ── Sleep Score — not implemented, show "--" ──
            view.findViewById<TextView>(R.id.txt_sleep_score).text = dash

            // ── Sleep Analytics ──
            try {
                val sleepRecords = FirestoreHealthRepository.getRecentSleepRecords(24)
                populateSleepAnalytics(view, sleepRecords)

                // Show the date of the sleep data (startTime of earliest record)
                val earliestStart = sleepRecords
                    .mapNotNull { it["startTime"] as? String }
                    .minOrNull()
                view.findViewById<TextView>(R.id.txt_sleep_sync_date).text =
                    formatSyncDate(earliestStart) ?: dash
            } catch (_: Exception) { /* leave default */ }
        }
    }

    private fun populateSleepAnalytics(view: View, sleepRecords: List<Map<String, Any?>>) {
        val txtTotal = view.findViewById<TextView>(R.id.txt_total_sleep_time)
        val txtDeep = view.findViewById<TextView>(R.id.txt_deep_duration)
        val txtLight = view.findViewById<TextView>(R.id.txt_light_duration)
        val txtRem = view.findViewById<TextView>(R.id.txt_rem_duration)
        val txtAwake = view.findViewById<TextView>(R.id.txt_awake_duration)
        val txtStart = view.findViewById<TextView>(R.id.txt_sleep_start)
        val txtEnd = view.findViewById<TextView>(R.id.txt_sleep_end)
        val sleepChart = view.findViewById<SleepPhaseChartView>(R.id.sleep_phase_chart)

        if (sleepRecords.isEmpty()) {
            val dash = getString(R.string.dash_value)
            txtTotal.text = dash
            txtDeep.text = dash
            txtLight.text = dash
            txtRem.text = dash
            txtAwake.text = dash
            txtStart.text = dash
            txtEnd.text = dash
            sleepChart.setAggregateData(0, 0, 0, 0)
            return
        }

        // Merge all sleep records from the window
        var totalMin = 0; var deepMin = 0; var lightMin = 0; var remMin = 0; var wakeMin = 0
        val allPhases = mutableListOf<SleepPhaseChartView.Phase>()

        // Process records oldest-first so phases appear chronologically
        for (rec in sleepRecords.reversed()) {
            totalMin += (rec["sleepDurationMinutes"] as? Number)?.toInt() ?: 0
            deepMin += (rec["deepSleepMinutes"] as? Number)?.toInt() ?: 0
            lightMin += (rec["lightSleepMinutes"] as? Number)?.toInt() ?: 0
            remMin += (rec["remMinutes"] as? Number)?.toInt() ?: 0
            wakeMin += (rec["wakeMinutes"] as? Number)?.toInt() ?: 0

            val rawPhases = rec["sleepPhases"] as? List<*>
            if (rawPhases != null) {
                rawPhases.mapNotNull { item ->
                    val m = item as? Map<*, *> ?: return@mapNotNull null
                    val type = m["type"] as? String ?: return@mapNotNull null
                    val dur = (m["durationMinutes"] as? Number)?.toInt() ?: 0
                    if (dur > 0) SleepPhaseChartView.Phase(type, dur) else null
                }.let { allPhases.addAll(it) }
            }
        }

        txtTotal.text = formatMinutes(totalMin)
        txtDeep.text = formatMinutes(deepMin)
        txtLight.text = formatMinutes(lightMin)
        txtRem.text = if (remMin > 0) formatMinutes(remMin) else "0 min"
        txtAwake.text = if (wakeMin > 0) formatMinutes(wakeMin) else "0 min"

        // Update the sleep phase chart — prefer detailed phases for chronological view
        if (allPhases.isNotEmpty()) {
            sleepChart.setPhaseData(allPhases)
        } else {
            sleepChart.setAggregateData(deepMin, lightMin, remMin, wakeMin)
        }

        // Start / end time: earliest start, latest end across all records
        val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US)
        val timeFmt = SimpleDateFormat("HH:mm", Locale.US)

        val startTimeStr = sleepRecords.mapNotNull { it["startTime"] as? String }.minOrNull()
        val endTimeStr = sleepRecords.mapNotNull { it["endTime"] as? String }.maxOrNull()

        if (startTimeStr != null) {
            try {
                val startDate = isoFmt.parse(startTimeStr)
                if (startDate != null) txtStart.text = timeFmt.format(startDate)
            } catch (_: Exception) {
                txtStart.text = getString(R.string.dash_value)
            }
        }
        if (endTimeStr != null) {
            try {
                val endDate = isoFmt.parse(endTimeStr)
                if (endDate != null) txtEnd.text = timeFmt.format(endDate)
            } catch (_: Exception) {
                txtEnd.text = getString(R.string.dash_value)
            }
        }
    }

    private fun formatMinutes(min: Int): String {
        val h = min / 60
        val m = min % 60
        return if (h > 0) "${h}h ${m}m" else "${m} min"
    }

    private fun formatSyncDate(isoTimestamp: String?): String? {
        if (isoTimestamp == null) return null
        return try {
            val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US)
            val displayFmt = SimpleDateFormat("dd MMM yyyy", Locale.US)
            val date = isoFmt.parse(isoTimestamp)
            if (date != null) displayFmt.format(date) else null
        } catch (_: Exception) { null }
    }

    // ── Pull-to-refresh: manual BLE sync ───────────────────

    private fun performManualSync(view: View, swipeRefresh: SwipeRefreshLayout) {
        if (isSyncing) {
            swipeRefresh.isRefreshing = false
            return
        }

        // Check ring connection
        if (!ConnectionPreflight.requireConnectedRing(
                this, bluetoothViewModel.connectionState.value
            )
        ) {
            swipeRefresh.isRefreshing = false
            Toast.makeText(requireContext(), R.string.ring_not_connected, Toast.LENGTH_SHORT).show()
            return
        }

        val mac = bluetoothViewModel.connectedDevice.value?.macAddress
        if (mac.isNullOrBlank()) {
            swipeRefresh.isRefreshing = false
            Toast.makeText(requireContext(), R.string.fetch_failed, Toast.LENGTH_SHORT).show()
            return
        }

        isSyncing = true
        val extractor = RingBleDataExtractor(requireContext().applicationContext)
        extractor.deviceMac = mac

        // Disconnect BleGattManager for exclusive SDK access
        val gattMgr = bluetoothViewModel.gattManager
        val deviceInfo = bluetoothViewModel.connectedDevice.value
        if (gattMgr?.isConnected() == true) {
            bluetoothViewModel.isSyncDisconnect = true
            gattMgr.disconnect()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val (json, records) = extractor.extractAllHistory()

                extractor.disconnectSdk()

                // Save export file
                val exportDir = File(requireContext().cacheDir, "ring_exports").also { it.mkdirs() }
                val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val file = File(exportDir, "ring_data_$timestamp.json")
                withContext(Dispatchers.IO) { file.writeText(json) }

                // Upload to Firestore
                if (records.isNotEmpty()) {
                    try {
                        FirestoreHealthRepository.uploadSyncSession(
                            records = records,
                            deviceMac = mac
                        )
                    } catch (_: Exception) { /* cached offline */ }
                }

                // Reconnect BleGattManager
                if (deviceInfo != null && gattMgr != null) {
                    gattMgr.connectDevice(deviceInfo)
                }
                bluetoothViewModel.isSyncDisconnect = false

                if (isAdded) {
                    Toast.makeText(requireContext(), R.string.sync_complete, Toast.LENGTH_SHORT).show()
                    loadDashboardData(view)
                }
            } catch (e: Exception) {
                if (isAdded) {
                    Toast.makeText(requireContext(), getString(R.string.sync_failed, e.message), Toast.LENGTH_SHORT).show()
                }
                // Try to reconnect even on failure
                if (deviceInfo != null && gattMgr != null) {
                    try { gattMgr.connectDevice(deviceInfo) } catch (_: Exception) {}
                }
                bluetoothViewModel.isSyncDisconnect = false
            } finally {
                isSyncing = false
                if (isAdded) swipeRefresh.isRefreshing = false
            }
        }
    }
}

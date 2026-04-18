package com.sleepalfa.sleepalfa

import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.firebase.auth.FirebaseAuth
import com.sleepalfa.sleepalfa.data.CachedHealthRepository
import com.sleepalfa.sleepalfa.data.FirestoreHealthRepository
import com.sleepalfa.sleepalfa.data.FirestoreUserRepository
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

    companion object {
        // Now pulled from BuildConfig so it changes based on debug/release builds.
        // See app/build.gradle.kts to update the Vercel URL.
        private val BACKEND_URL = BuildConfig.BACKEND_URL
    }

    private val bluetoothViewModel: BluetoothViewModel by activityViewModels()
    private var isSyncing = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val swipeRefresh = view.findViewById<SwipeRefreshLayout>(R.id.swipe_refresh)
        val sleepChart = view.findViewById<SleepPhaseChartView>(R.id.sleep_phase_chart)

        // Disable pull-to-refresh while the user is interacting with the sleep chart
        sleepChart.onTouchActiveChanged = { active ->
            swipeRefresh.isEnabled = !active
        }

        // ── Greeting ──
        setupGreeting(view)

        // ── Card navigation ──
        view.findViewById<View>(R.id.card_challenge).setOnClickListener {
            findNavController().navigate(R.id.nav_challenges)
        }
        view.findViewById<View>(R.id.card_alert_breathing).setOnClickListener {
            findNavController().navigate(R.id.nav_sleep_insights)
        }
        view.findViewById<View>(R.id.card_sleep_insights).setOnClickListener {
            findNavController().navigate(R.id.nav_sleep_insights)
        }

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

    // ── Greeting based on time of day ──────────────────────

    private fun setupGreeting(view: View) {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val greeting = when {
            hour < 5  -> "Good Night"
            hour < 12 -> "Good Morning"
            hour < 17 -> "Good Afternoon"
            hour < 21 -> "Good Evening"
            else      -> "Good Night"
        }

        val txtGreeting = view.findViewById<TextView>(R.id.txt_greeting)
        view.findViewById<TextView>(R.id.txt_last_synced).text =
            getString(R.string.home_synced_just_now)

        // Load saved name from Firestore first, fall back to Auth displayName
        viewLifecycleOwner.lifecycleScope.launch {
            var name: String? = null
            try {
                val profile = FirestoreUserRepository.loadProfile()
                name = profile?.username?.takeIf { it.isNotBlank() }
            } catch (_: Exception) { /* fall through */ }
            if (name == null) {
                name = FirebaseAuth.getInstance().currentUser
                    ?.displayName?.takeIf { it.isNotBlank() }
            }
            if (isAdded) {
                txtGreeting.text = "$greeting, ${name ?: "User"}"
            }
        }

        // Show immediately with Auth name while Firestore loads
        val quickName = FirebaseAuth.getInstance().currentUser
            ?.displayName?.takeIf { it.isNotBlank() } ?: "User"
        txtGreeting.text = "$greeting, $quickName"
    }

    // ── Load latest metrics from Firestore ──────────────────

    private fun loadDashboardData(view: View) {
        viewLifecycleOwner.lifecycleScope.launch {
            if (!isAdded) return@launch
            val dash = getString(R.string.dash_value)

            // ── Sleep Score (from backend, cached locally) ──
            try {
                val dateFmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                val todayStr = dateFmt.format(java.util.Date())
                val result = CachedHealthRepository.getSleepScore(todayStr)
                view.findViewById<TextView>(R.id.txt_sleep_score).text =
                    if (result != null) "${result.first}" else dash
            } catch (_: Exception) {
                view.findViewById<TextView>(R.id.txt_sleep_score).text = dash
            }

            // ── Sleep Analytics ──
            try {
                val sleepRecords = CachedHealthRepository.getRecentSleepRecords(24)
                Log.d("HomeFragment", "getRecentSleepRecords: ${sleepRecords.size} records")
                if (sleepRecords.isNotEmpty()) {
                    val first = sleepRecords.first()
                    Log.d("HomeFragment", "First record keys: ${first.keys}, phases=${((first["phases"] ?: first["sleepPhases"]) as? List<*>)?.size ?: "null"}")
                }
                populateSleepAnalytics(view, sleepRecords)

                // Update "Synced …" with the date of the sleep data
                val earliestStart = sleepRecords
                    .mapNotNull { it["startTime"] as? String }
                    .minOrNull()
                val syncLabel = formatSyncDate(earliestStart)
                view.findViewById<TextView>(R.id.txt_last_synced).text =
                    if (syncLabel != null) getString(R.string.home_synced_format, syncLabel)
                    else getString(R.string.home_synced_just_now)
            } catch (_: Exception) { /* leave default */ }
        }
    }

    private fun populateSleepAnalytics(view: View, sleepRecords: List<Map<String, Any?>>) {
        val txtDeep = view.findViewById<TextView>(R.id.txt_deep_duration)
        val txtLight = view.findViewById<TextView>(R.id.txt_light_duration)
        val txtRem = view.findViewById<TextView>(R.id.txt_rem_duration)
        val txtNap = view.findViewById<TextView>(R.id.txt_nap_summary)
        val sleepChart = view.findViewById<SleepPhaseChartView>(R.id.sleep_phase_chart)

        if (sleepRecords.isEmpty()) {
            val dash = getString(R.string.dash_value)
            txtDeep.text = dash
            txtLight.text = dash
            txtRem.text = dash
            txtNap.visibility = View.GONE
            sleepChart.setAggregateData(0, 0, 0, 0)
            return
        }

        val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US)
        val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault())

        // Collect all phases from all records (oldest-first)
        val allPhases = mutableListOf<SleepPhaseChartView.Phase>()
        for (rec in sleepRecords.reversed()) {
            val rawPhases = (rec["phases"] ?: rec["sleepPhases"]) as? List<*>
            if (rawPhases != null) {
                rawPhases.mapNotNull { item ->
                    val m = item as? Map<*, *> ?: return@mapNotNull null
                    val type = (m["sleepTypeLabel"] ?: m["type"]) as? String ?: return@mapNotNull null
                    val dur = (m["durationSeconds"] as? Number)?.let { it.toInt() / 60 }
                        ?: (m["durationMinutes"] as? Number)?.toInt()
                        ?: 0
                    val tsStr = m["startTimestamp"] as? String
                    val tsMs = if (tsStr != null) {
                        try { isoFmt.parse(tsStr)?.time ?: 0L } catch (_: Exception) { 0L }
                    } else 0L
                    if (dur > 0) SleepPhaseChartView.Phase(type, dur, tsMs) else null
                }.let { allPhases.addAll(it) }
            }
        }

        val nowMs = System.currentTimeMillis()

        // Get timestamped, non-awake phases sorted chronologically
        var sleepPhases = allPhases.filter { it.startTimeMs > 0 && it.type != "awake" }
            .sortedBy { it.startTimeMs }

        if (sleepPhases.isEmpty() && allPhases.isNotEmpty()) {
            // Fallback: build synthetic timestamps
            val startStr = sleepRecords.mapNotNull { it["startTime"] as? String }.minOrNull()
            val baseMs = if (startStr != null) {
                try { isoFmt.parse(startStr)?.time ?: nowMs } catch (_: Exception) { nowMs }
            } else nowMs
            var cursor = baseMs
            sleepPhases = allPhases.filter { it.type != "awake" }.map { p ->
                val ph = SleepPhaseChartView.Phase(p.type, p.durationMinutes, cursor)
                cursor += p.durationMinutes * 60_000L
                ph
            }
        }

        if (sleepPhases.isEmpty()) {
            val dash = getString(R.string.dash_value)
            txtDeep.text = dash; txtLight.text = dash; txtRem.text = dash
            txtNap.visibility = View.GONE
            sleepChart.setAggregateData(0, 0, 0, 0)
            return
        }

        // ── Split phases into sessions (gap > 60min = new session) ──
        val sessionGapMs = 60 * 60_000L
        val sessions = mutableListOf<MutableList<SleepPhaseChartView.Phase>>()
        var currentSession = mutableListOf(sleepPhases.first())
        for (i in 1 until sleepPhases.size) {
            val prevEnd = sleepPhases[i - 1].startTimeMs +
                sleepPhases[i - 1].durationMinutes * 60_000L
            if (sleepPhases[i].startTimeMs - prevEnd > sessionGapMs) {
                sessions.add(currentSession)
                currentSession = mutableListOf()
            }
            currentSession.add(sleepPhases[i])
        }
        sessions.add(currentSession)

        // Pick the longest session as "main night"
        val mainSession = sessions.maxByOrNull { session ->
            session.sumOf { it.durationMinutes }
        } ?: sessions.first()

        // Other sessions = naps
        val napSessions = sessions.filter { it !== mainSession }

        // ── Compute durations for the main session only ──
        var deepMin = 0; var lightMin = 0; var remMin = 0
        for (p in mainSession) {
            when (p.type) {
                "deep" -> deepMin += p.durationMinutes
                "light" -> lightMin += p.durationMinutes
                "rem" -> remMin += p.durationMinutes
            }
        }
        txtDeep.text = formatMinutes(deepMin)
        txtLight.text = formatMinutes(lightMin)
        txtRem.text = if (remMin > 0) formatMinutes(remMin) else "0 min"

        // ── Nap summary ──
        if (napSessions.isNotEmpty()) {
            val napTotalMin = napSessions.sumOf { sess -> sess.sumOf { it.durationMinutes } }
            val napStart = napSessions.first().first().startTimeMs
            val napTimeStr = timeFmt.format(Date(napStart))
            txtNap.text = "+ ${formatMinutes(napTotalMin)} nap at $napTimeStr"
            txtNap.visibility = View.VISIBLE
        } else {
            txtNap.visibility = View.GONE
        }

        // ── Build filled phases for chart (main session only) ──
        val filledPhases = mutableListOf<SleepPhaseChartView.Phase>()
        val sessionStart = mainSession.first().startTimeMs
        for (i in mainSession.indices) {
            // Gap before this phase = awake
            val expectedStart = if (i == 0) sessionStart
            else mainSession[i - 1].startTimeMs + mainSession[i - 1].durationMinutes * 60_000L
            val gapMin = ((mainSession[i].startTimeMs - expectedStart) / 60_000L).toInt()
            if (gapMin > 0) {
                filledPhases.add(SleepPhaseChartView.Phase("awake", gapMin, expectedStart))
            }
            filledPhases.add(mainSession[i])
        }

        sleepChart.setData(filledPhases, nowMs)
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
                        // Invalidate local cache for synced date range
                        val syncedDates = records.mapNotNull { it.collectionTime.take(10) }
                        val minDate = syncedDates.minOrNull()
                        val maxDate = syncedDates.maxOrNull()
                        if (minDate != null && maxDate != null) {
                            CachedHealthRepository.invalidateDateRange(minDate, maxDate)
                        }

                        // Eager: pre-cache sleep scores for the last 7 days
                        try {
                            val cal = Calendar.getInstance()
                            val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                                timeZone = java.util.TimeZone.getTimeZone("UTC")
                            }
                            val dates = (0 until 7).map { i ->
                                cal.timeInMillis = System.currentTimeMillis()
                                cal.add(Calendar.DAY_OF_MONTH, -i)
                                fmt.format(cal.time)
                            }
                            CachedHealthRepository.batchSleepScore(dates)
                        } catch (_: Exception) {
                            // Non-critical — scores will be lazy-computed later
                        }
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

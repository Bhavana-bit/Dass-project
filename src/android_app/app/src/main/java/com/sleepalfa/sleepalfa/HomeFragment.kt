package com.sleepalfa.sleepalfa

import android.graphics.Typeface
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.firebase.auth.FirebaseAuth
import com.sleepalfa.sleepalfa.data.CachedHealthRepository
import com.sleepalfa.sleepalfa.data.FirestoreHealthRepository
import com.sleepalfa.sleepalfa.data.FirestoreUserRepository
import com.sleepalfa.sleepalfa.bluetooth.BleGattManager
import com.sleepalfa.sleepalfa.extraction.sleepring.RingBleDataExtractor
import com.sleepalfa.sleepalfa.sdc.SharedPrefsSdcRepository
import com.sleepalfa.sleepalfa.sdc.SdcRules
import com.sleepalfa.sleepalfa.sleepinsights.SleepInsight
import com.sleepalfa.sleepalfa.sleepinsights.SleepInsightViewModel
import com.sleepalfa.sleepalfa.util.ConnectionPreflight
import com.sleepalfa.sleepalfa.util.SyncTimePrefs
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
    private lateinit var insightViewModel: SleepInsightViewModel
    private var isSyncing = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val swipeRefresh = view.findViewById<SwipeRefreshLayout>(R.id.swipe_refresh)

        // ── Score font: force Inter Black + fake bold for extra thickness ──
        val scoreView = view.findViewById<TextView>(R.id.txt_sleep_score)
        val interBlack = resources.getFont(R.font.inter_black)
        scoreView.typeface = Typeface.create(interBlack, 900, false)
        scoreView.paint.isFakeBoldText = true

        // ── Greeting ──
        setupGreeting(view)

        // ── Ring status button (top-right of header) ──
        setupRingStatusButton(view, swipeRefresh)

        // ── Card navigation ──
        view.findViewById<View>(R.id.card_challenge).setOnClickListener {
            findNavController().navigate(R.id.nav_challenges)
        }

        // ── Dynamic insight cards ──
        insightViewModel = ViewModelProvider(this)[SleepInsightViewModel::class.java]
        insightViewModel.insights.observe(viewLifecycleOwner) { insights ->
            populateInsightCards(view, insights)
        }
        insightViewModel.loadInsights()

        // Load dashboard data from Firestore
        loadDashboardData(view)
        loadChallengeProgress(view)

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
        view.findViewById<TextView>(R.id.txt_last_synced).text = formatLastSyncLabel()

        // Load saved name from Firestore first, fall back to Auth displayName / email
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
            if (name == null) {
                name = FirebaseAuth.getInstance().currentUser
                    ?.email?.substringBefore('@')?.takeIf { it.isNotBlank() }
            }
            if (isAdded) {
                txtGreeting.text = "$greeting, ${firstName(name)}"
            }
        }

        // Show immediately with Auth name while Firestore loads
        val user = FirebaseAuth.getInstance().currentUser
        val quickName = user?.displayName?.takeIf { it.isNotBlank() }
            ?: user?.email?.substringBefore('@')?.takeIf { it.isNotBlank() }
        txtGreeting.text = "$greeting, ${firstName(quickName)}"
    }

    /** Extract first name and capitalise it. */
    private fun firstName(full: String?): String {
        if (full.isNullOrBlank()) return "there"
        val first = full.trim().split("\\s+".toRegex()).first()
        return first.replaceFirstChar { it.uppercaseChar() }
    }

    // ── Ring connection status button ──────────────────────

    private fun setupRingStatusButton(view: View, swipeRefresh: SwipeRefreshLayout) {
        val btnRing = view.findViewById<android.widget.ImageView>(R.id.btn_ring_status)

        // Tint reflects current connection state
        bluetoothViewModel.connectionState.observe(viewLifecycleOwner) { state ->
            val tint = when (state) {
                BleGattManager.ConnectionState.CONNECTED ->
                    androidx.core.content.ContextCompat.getColor(requireContext(), R.color.status_good)
                BleGattManager.ConnectionState.CONNECTING,
                BleGattManager.ConnectionState.BONDING,
                BleGattManager.ConnectionState.DISCOVERING_SERVICES ->
                    androidx.core.content.ContextCompat.getColor(requireContext(), R.color.status_warning)
                else ->
                    androidx.core.content.ContextCompat.getColor(requireContext(), R.color.status_bad)
            }
            btnRing.imageTintList = android.content.res.ColorStateList.valueOf(tint)
        }

        btnRing.setOnClickListener {
            val state = bluetoothViewModel.connectionState.value
            if (state == BleGattManager.ConnectionState.CONNECTED) {
                // Ring connected → trigger a sync
                performManualSync(view, swipeRefresh)
            } else {
                // No ring connected → go to scanner / add device
                findNavController().navigate(R.id.action_global_scanner)
            }
        }
    }

    // ── Load latest metrics from Firestore ──────────────────

    private fun loadDashboardData(view: View) {
        viewLifecycleOwner.lifecycleScope.launch {
            if (!isAdded) return@launch
            val dash = getString(R.string.dash_value)
            val dateFmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)

            // ── Sleep Analytics (fetch first so we can derive score date) ──
            var sleepRecords = emptyList<Map<String, Any?>>()
            try {
                sleepRecords = CachedHealthRepository.getRecentSleepRecords(72)
                Log.d("HomeFragment", "getRecentSleepRecords: ${sleepRecords.size} records")
                if (sleepRecords.isNotEmpty()) {
                    val first = sleepRecords.first()
                    Log.d("HomeFragment", "First record keys: ${first.keys}, phases=${((first["phases"] ?: first["sleepPhases"]) as? List<*>)?.size ?: "null"}")
                }
                populateSleepAnalytics(view, sleepRecords)

                // Update "Last sync …" from persisted timestamp (same as Profile screen)
                view.findViewById<TextView>(R.id.txt_last_synced).text = formatLastSyncLabel()
            } catch (_: Exception) { /* leave default */ }

            // ── Sleep Score — use latest sleep record date, fall back to yesterday ──
            try {
                val scoreDate = sleepRecords
                    .mapNotNull { (it["startDate"] as? String) ?: (it["startTime"] as? String)?.take(10) }
                    .maxOrNull()
                    ?: run {
                        val cal = java.util.Calendar.getInstance()
                        cal.add(java.util.Calendar.DAY_OF_MONTH, -1)
                        dateFmt.format(cal.time)
                    }
                val result = CachedHealthRepository.getSleepScore(scoreDate)
                view.findViewById<TextView>(R.id.txt_sleep_score).text =
                    if (result != null && result.first > 0) "${result.first}" else dash
            } catch (_: Exception) {
                view.findViewById<TextView>(R.id.txt_sleep_score).text = dash
            }
        }
    }

    private fun loadChallengeProgress(view: View) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val repo = SharedPrefsSdcRepository(requireContext())
        val state = repo.load(uid) ?: return
        val total = SdcRules.totalScore(state.dailyScores)
        view.findViewById<TextView>(R.id.txt_challenge_score).text = "$total / 105"
        view.findViewById<ProgressBar>(R.id.progress_challenge).progress = total
    }

    private fun populateInsightCards(view: View, insights: List<SleepInsight>) {
        val container = view.findViewById<LinearLayout>(R.id.container_insights)
        container.removeAllViews()

        val triggered = insights.filter { it.triggered }.take(2)
        if (triggered.isEmpty()) return

        val ctx = requireContext()
        val dp16 = (16 * resources.displayMetrics.density).toInt()
        val dp12 = (12 * resources.displayMetrics.density).toInt()
        val dp8 = (8 * resources.displayMetrics.density).toInt()
        val dp6 = (6 * resources.displayMetrics.density).toInt()
        val dp4 = (4 * resources.displayMetrics.density).toInt()

        for (insight in triggered) {
            val bgRes: Int
            val emoji: String
            val severityLabel: String
            val severityColor: Int
            when (insight.severity) {
                SleepInsight.Severity.URGENT -> {
                    bgRes = R.drawable.bg_card_alert_red
                    emoji = "🔴"
                    severityLabel = getString(R.string.insights_severity_urgent)
                    severityColor = ContextCompat.getColor(ctx, R.color.semantic_danger_vivid)
                }
                SleepInsight.Severity.ATTENTION -> {
                    bgRes = R.drawable.bg_card_alert_yellow
                    emoji = "🟡"
                    severityLabel = getString(R.string.insights_severity_attention)
                    severityColor = ContextCompat.getColor(ctx, R.color.semantic_warning_vivid)
                }
                SleepInsight.Severity.WELL -> {
                    bgRes = R.drawable.bg_card_alert_teal
                    emoji = "🟢"
                    severityLabel = getString(R.string.insights_severity_good)
                    severityColor = ContextCompat.getColor(ctx, R.color.semantic_insights_vivid)
                }
            }

            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(bgRes)
                setPadding(dp16, dp16, dp16, dp16)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp12 }
                setOnClickListener {
                    findNavController().navigate(R.id.nav_sleep_insights)
                }
            }

            // Severity row (emoji + label)
            val severityRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            val emojiView = TextView(ctx).apply {
                text = emoji
                textSize = 10f
                setPadding(0, 0, dp8, 0)
            }
            val labelView = TextView(ctx).apply {
                text = severityLabel
                setTextColor(severityColor)
                textSize = 10f
                typeface = resources.getFont(R.font.inter_bold)
                letterSpacing = 0.05f
            }
            severityRow.addView(emojiView)
            severityRow.addView(labelView)
            card.addView(severityRow)

            // Title
            val titleView = TextView(ctx).apply {
                text = insight.title
                setTextColor(ContextCompat.getColor(ctx, R.color.white))
                textSize = 15f
                typeface = resources.getFont(R.font.poppins_semibold)
                setPadding(0, dp6, 0, 0)
            }
            card.addView(titleView)

            // Message
            val messageView = TextView(ctx).apply {
                text = insight.message
                setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
                textSize = 13f
                typeface = resources.getFont(R.font.inter)
                setPadding(0, dp4, 0, 0)
            }
            card.addView(messageView)

            // "View Details ›" link
            val linkView = TextView(ctx).apply {
                text = getString(R.string.view_details)
                setTextColor(severityColor)
                textSize = 13f
                typeface = resources.getFont(R.font.inter_bold)
                setPadding(0, dp8, 0, 0)
            }
            card.addView(linkView)

            container.addView(card)
        }
    }

    private fun populateSleepAnalytics(view: View, sleepRecords: List<Map<String, Any?>>) {
        val txtDeep = view.findViewById<TextView>(R.id.txt_deep_duration)
        val txtLight = view.findViewById<TextView>(R.id.txt_light_duration)
        val txtRem = view.findViewById<TextView>(R.id.txt_rem_duration)
        val txtAwake = view.findViewById<TextView>(R.id.txt_awake_duration)
        val txtNap = view.findViewById<TextView>(R.id.txt_nap_summary)

        if (sleepRecords.isEmpty()) {
            val dash = getString(R.string.dash_value)
            txtDeep.text = dash
            txtLight.text = dash
            txtRem.text = dash
            txtAwake.text = dash
            txtNap.visibility = View.GONE
            return
        }

        val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US)
        val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault())

        // Lightweight phase representation (timestamp in ms; 0 if unknown)
        data class PhaseInfo(val type: String, val durationMinutes: Int, val startTimeMs: Long)

        // Collect all phases from all records (oldest-first)
        val allPhases = mutableListOf<PhaseInfo>()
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
                    if (dur > 0) PhaseInfo(type, dur, tsMs) else null
                }.let { allPhases.addAll(it) }
            }
        }

        // Get timestamped, non-awake phases sorted chronologically
        val sleepPhases = allPhases.filter { it.startTimeMs > 0 && it.type != "awake" }
            .sortedBy { it.startTimeMs }

        if (sleepPhases.isEmpty()) {
            // Fallback: just sum totals across everything (no session split)
            var deepMin = 0; var lightMin = 0; var remMin = 0; var awakeMin = 0
            for (p in allPhases) {
                when (p.type) {
                    "deep" -> deepMin += p.durationMinutes
                    "light" -> lightMin += p.durationMinutes
                    "rem" -> remMin += p.durationMinutes
                    "awake" -> awakeMin += p.durationMinutes
                }
            }
            val dash = getString(R.string.dash_value)
            txtDeep.text = if (deepMin > 0) formatMinutes(deepMin) else dash
            txtLight.text = if (lightMin > 0) formatMinutes(lightMin) else dash
            txtRem.text = if (remMin > 0) formatMinutes(remMin) else dash
            txtAwake.text = if (awakeMin > 0) formatMinutes(awakeMin) else dash
            txtNap.visibility = View.GONE
            return
        }

        // ── Split phases into sessions (gap > 60min = new session) ──
        val sessionGapMs = 60 * 60_000L
        val sessions = mutableListOf<MutableList<PhaseInfo>>()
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
        var deepMin = 0; var lightMin = 0; var remMin = 0; var awakeMin = 0
        for (p in mainSession) {
            when (p.type) {
                "deep" -> deepMin += p.durationMinutes
                "light" -> lightMin += p.durationMinutes
                "rem" -> remMin += p.durationMinutes
                "awake" -> awakeMin += p.durationMinutes
            }
        }
        // Also count awake phases from all phases for the main session time window
        val mainStart = mainSession.first().startTimeMs
        val mainEnd = mainSession.last().startTimeMs + mainSession.last().durationMinutes * 60_000L
        for (p in allPhases) {
            if (p.type == "awake" && p.startTimeMs in mainStart..mainEnd) {
                awakeMin += p.durationMinutes
            }
        }
        txtDeep.text = formatMinutes(deepMin)
        txtLight.text = formatMinutes(lightMin)
        txtRem.text = if (remMin > 0) formatMinutes(remMin) else "0 min"
        txtAwake.text = if (awakeMin > 0) formatMinutes(awakeMin) else "0 min"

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
    }

    private fun formatMinutes(min: Int): String {
        val h = min / 60
        val m = min % 60
        return if (h > 0) "${h}h ${m}m" else "${m} min"
    }

    /** Format the persisted last-sync timestamp for display in the header. */
    private fun formatLastSyncLabel(): String {
        val ms = SyncTimePrefs.getLastSyncMs(requireContext())
        if (ms <= 0L) return getString(R.string.home_not_synced)
        val now = System.currentTimeMillis()
        val diff = now - ms
        return when {
            diff < 60_000L -> getString(R.string.home_synced_just_now)
            diff < 60 * 60_000L -> {
                val mins = (diff / 60_000L).toInt()
                getString(R.string.home_synced_format, "$mins min ago")
            }
            diff < 24 * 60 * 60_000L -> {
                val hours = (diff / (60 * 60_000L)).toInt()
                getString(R.string.home_synced_format, "$hours hr ago")
            }
            else -> {
                val fmt = SimpleDateFormat("MMM d, h:mm a", Locale.US)
                getString(R.string.home_synced_format, fmt.format(Date(ms)))
            }
        }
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
                    SyncTimePrefs.setLastSyncNow(requireContext())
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

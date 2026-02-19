package com.sleepalfa.sleepalfa.bluetooth

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * BleScanner handles Bluetooth Low Energy device discovery.
 * It scans for nearby BLE devices and provides detailed information
 * about each discovered device.
 *
 * Features:
 * - Configurable scan duration
 * - Filters for wearable devices
 * - Deduplication of discovered devices
 * - Detailed device information via BleDeviceInfo
 *
 * Note: Requires appropriate permissions before scanning.
 * Use PermissionManager to check/request permissions.
 */
class BleScanner(
    private val context: Context,
    private val bluetoothAdapter: BluetoothAdapter
) {
    companion object {
        private const val TAG = "BleScanner"
        private const val DEFAULT_SCAN_DURATION = 30_000L
    }

    // Callbacks for scan events

    /** Called when a device is found (legacy - device name only) */
    var onDeviceFound: ((String) -> Unit)? = null

    /** Called when a device is found with full device info */
    var onDeviceDiscovered: ((BleDeviceInfo) -> Unit)? = null

    /** Called when scan is stopped */
    var onScanStopped: (() -> Unit)? = null

    /** Called when scan fails */
    var onScanFailed: ((Int, String) -> Unit)? = null

    /** Called when scanning state changes */
    var onScanningStateChanged: ((Boolean) -> Unit)? = null

    private val scanner: BluetoothLeScanner?
        get() = bluetoothAdapter.bluetoothLeScanner

    private var isScanning = false
    private val handler = Handler(Looper.getMainLooper())
    private var scanDuration = DEFAULT_SCAN_DURATION

    // Track discovered devices to avoid duplicates
    private val discoveredDevices = mutableMapOf<String, BleDeviceInfo>()

    // Configuration options
    private var filterWearablesOnly = false
    private var reportDuplicates = false

    /**
     * Configure the scanner settings
     *
     * @param duration Scan duration in milliseconds
     * @param wearablesOnly Only report devices likely to be wearables
     * @param allowDuplicates Report the same device multiple times
     */
    fun configure(
        duration: Long = DEFAULT_SCAN_DURATION,
        wearablesOnly: Boolean = false,
        allowDuplicates: Boolean = false
    ) {
        scanDuration = duration
        filterWearablesOnly = wearablesOnly
        reportDuplicates = allowDuplicates
    }

    /**
     * Start BLE scanning.
     * Will automatically stop after the configured duration.
     *
     * @return true if scan started successfully, false otherwise
     */
    /**
     * Checks scan permission just before use.
     * API 31+: BLUETOOTH_SCAN
     * API 30 : ACCESS_FINE_LOCATION
     */
    private fun hasScanPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED
        else
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

    @Suppress("MissingPermission")
    fun startScan(): Boolean {
        // ── Pre-flight: permission ──
        if (!hasScanPermission()) {
            Log.e(TAG, "Scan permission not granted")
            onScanFailed?.invoke(-4, "Scan permission not granted")
            return false
        }

        // ── Pre-flight: Bluetooth adapter ──
        if (!bluetoothAdapter.isEnabled) {
            Log.e(TAG, "Bluetooth is OFF")
            onScanFailed?.invoke(-1, "Bluetooth is disabled")
            return false
        }

        val bleScanner = scanner
        if (bleScanner == null) {
            Log.e(TAG, "BLE Scanner not available")
            onScanFailed?.invoke(-2, "BLE Scanner not available")
            return false
        }

        if (isScanning) {
            Log.w(TAG, "Scan already in progress")
            return false
        }

        Log.d(TAG, "Starting BLE scan (duration: ${scanDuration}ms)")

        // Clear previous results
        discoveredDevices.clear()

        // Configure scan settings for optimal discovery
        val scanSettings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setReportDelay(0) // Report results immediately
            .build()

        // Start scan with settings (no filters to get all devices)
        try {
            bleScanner.startScan(null, scanSettings, scanCallback)
            isScanning = true
            onScanningStateChanged?.invoke(true)

            // Schedule automatic stop
            handler.postDelayed({
                stopScan()
            }, scanDuration)

            return true
        } catch (e: SecurityException) {
            Log.e(TAG, "Security exception during scan start: ${e.message}")
            onScanFailed?.invoke(-3, "Permission denied: ${e.message}")
            return false
        }
    }

    /**
     * Stop BLE scanning.
     */
    @Suppress("MissingPermission")
    fun stopScan() {
        if (!isScanning) return

        try {
            scanner?.stopScan(scanCallback)
        } catch (e: SecurityException) {
            Log.e(TAG, "Security exception during scan stop: ${e.message}")
        }

        isScanning = false
        handler.removeCallbacksAndMessages(null)

        Log.d(TAG, "Stopped BLE scan. Found ${discoveredDevices.size} unique devices")

        onScanningStateChanged?.invoke(false)
        onScanStopped?.invoke()
    }

    /**
     * Check if scanning is in progress
     */
    fun isCurrentlyScanning(): Boolean = isScanning

    /**
     * Get all discovered devices
     */
    fun getDiscoveredDevices(): List<BleDeviceInfo> {
        return discoveredDevices.values.toList()
    }

    /**
     * Get discovered devices filtered by criteria
     *
     * @param wearablesOnly Only return likely wearable devices
     * @param minSignalStrength Minimum RSSI value (e.g., -70)
     */
    fun getFilteredDevices(
        wearablesOnly: Boolean = false,
        minSignalStrength: Int? = null
    ): List<BleDeviceInfo> {
        return discoveredDevices.values.filter { device ->
            val passesWearableFilter = !wearablesOnly || device.isLikelyWearable
            val passesSignalFilter = minSignalStrength == null || device.rssi >= minSignalStrength
            passesWearableFilter && passesSignalFilter
        }.sortedByDescending { it.rssi }
    }

    /**
     * Get only wearable devices
     */
    fun getWearableDevices(): List<BleDeviceInfo> {
        return discoveredDevices.values
            .filter { it.isLikelyWearable }
            .sortedByDescending { it.rssi }
    }

    private val scanCallback = object : ScanCallback() {

        override fun onScanResult(callbackType: Int, result: ScanResult) {
            handleScanResult(result)
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach { handleScanResult(it) }
        }

        override fun onScanFailed(errorCode: Int) {
            val errorMessage = when (errorCode) {
                SCAN_FAILED_ALREADY_STARTED -> "Scan already started"
                SCAN_FAILED_APPLICATION_REGISTRATION_FAILED -> "Application registration failed"
                SCAN_FAILED_INTERNAL_ERROR -> "Internal error"
                SCAN_FAILED_FEATURE_UNSUPPORTED -> "Feature unsupported"
                else -> "Unknown error"
            }

            Log.e(TAG, "Scan failed: $errorCode - $errorMessage")
            isScanning = false
            onScanningStateChanged?.invoke(false)
            onScanFailed?.invoke(errorCode, errorMessage)
            onScanStopped?.invoke()
        }
    }

    @Suppress("MissingPermission")
    private fun handleScanResult(result: ScanResult) {
        try {
            val deviceInfo = BleDeviceInfo.fromScanResult(result)
            val macAddress = deviceInfo.macAddress

            // Check if we should report this device
            val isNew = !discoveredDevices.containsKey(macAddress)
            val shouldReport = isNew || reportDuplicates

            // Check wearable filter
            if (filterWearablesOnly && !deviceInfo.isLikelyWearable) {
                return
            }

            // Update or add to discovered devices
            discoveredDevices[macAddress] = deviceInfo

            if (shouldReport) {
                val name = deviceInfo.name

                // Log discovery
                if (isNew) {
                    Log.d(TAG, "New BLE Device: ${deviceInfo.getDisplayName()} " +
                            "(RSSI: ${deviceInfo.rssi}, Wearable: ${deviceInfo.isLikelyWearable})")
                }

                // Notify via callbacks
                if (!name.isNullOrEmpty()) {
                    onDeviceFound?.invoke(name)
                }
                onDeviceDiscovered?.invoke(deviceInfo)
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "Security exception reading scan result: ${e.message}")
        }
    }
}

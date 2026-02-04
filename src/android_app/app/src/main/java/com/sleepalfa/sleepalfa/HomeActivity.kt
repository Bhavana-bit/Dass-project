package com.sleepalfa.sleepalfa

import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import com.sleepalfa.sleepalfa.bluetooth.BleDeviceInfo
import com.sleepalfa.sleepalfa.bluetooth.BleScanner
import com.sleepalfa.sleepalfa.bluetooth.BluetoothStateManager
import com.sleepalfa.sleepalfa.permissions.PermissionManager

class HomeActivity : AppCompatActivity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var bleScanner: BleScanner
    private lateinit var permissionManager: PermissionManager
    private lateinit var stateManager: BluetoothStateManager

    private lateinit var devicesText: TextView
    private lateinit var scanButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)

        if (!prefs.getBoolean(KEY_LOGGED_IN, false)) {
            navigateToLogin()
            return
        }

        setContentView(R.layout.activity_home)

        val email = prefs.getString(KEY_EMAIL, null)
        val welcomeText = findViewById<TextView>(R.id.text_welcome)
        welcomeText.text = if (email.isNullOrBlank()) {
            getString(R.string.welcome_user)
        } else {
            getString(R.string.welcome_user_named, email)
        }

        val logoutButton = findViewById<Button>(R.id.button_logout)
        logoutButton.setOnClickListener {
            prefs.edit { putBoolean(KEY_LOGGED_IN, false) }
            navigateToLogin()
        }

        scanButton = findViewById(R.id.btnScan)
        devicesText = findViewById(R.id.txtDevices)

        // Initialize Permission Manager
        permissionManager = PermissionManager(this)
        permissionManager.initialize()

        // Initialize Bluetooth State Manager
        stateManager = BluetoothStateManager(this)
        setupStateManager()

        // Initialize BLE Scanner
        val bluetoothManager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        val bluetoothAdapter = bluetoothManager.adapter

        bleScanner = BleScanner(bluetoothAdapter)
        setupBleScanner()

        scanButton.setOnClickListener {
            startBleScan()
        }
    }

    private fun setupStateManager() {
        stateManager.setListener(object : BluetoothStateManager.StateChangeListener {
            override fun onBluetoothStateChanged(enabled: Boolean) {
                runOnUiThread {
                    if (!enabled) {
                        showBluetoothDisabledAlert()
                        if (bleScanner.isCurrentlyScanning()) {
                            bleScanner.stopScan()
                            devicesText.text = getString(R.string.bluetooth_disabled_message)
                        }
                    }
                }
            }

            override fun onLocationStateChanged(enabled: Boolean) {
                runOnUiThread {
                    if (!enabled) {
                        showLocationDisabledAlert()
                        if (bleScanner.isCurrentlyScanning()) {
                            bleScanner.stopScan()
                            devicesText.text = getString(R.string.location_disabled_message)
                        }
                    }
                }
            }

            override fun onStateChanged(state: BluetoothStateManager.SystemState) {
                runOnUiThread {
                    updateScanButtonState(state)
                }
            }
        })

        stateManager.register()
    }

    private fun setupBleScanner() {
        // Configure scanner for wearable devices
        bleScanner.configure(
            duration = 30_000L,
            wearablesOnly = false, // Show all devices, but mark wearables
            allowDuplicates = false
        )

        // Legacy callback for device name
        bleScanner.onDeviceFound = { deviceName ->
            runOnUiThread {
                devicesText.append("\n• $deviceName")
            }
        }

        // New callback with full device info
        bleScanner.onDeviceDiscovered = { deviceInfo ->
            runOnUiThread {
                appendDeviceInfo(deviceInfo)
            }
        }

        bleScanner.onScanStopped = {
            runOnUiThread {
                scanButton.isEnabled = true
                scanButton.text = getString(R.string.scan_bluetooth_devices)

                val deviceCount = bleScanner.getDiscoveredDevices().size
                val wearableCount = bleScanner.getWearableDevices().size
                devicesText.append("\n\n--- Scan Complete ---")
                devicesText.append("\nFound $deviceCount devices ($wearableCount wearables)")
            }
        }

        bleScanner.onScanFailed = { errorCode, errorMessage ->
            runOnUiThread {
                scanButton.isEnabled = true
                scanButton.text = getString(R.string.scan_bluetooth_devices)
                devicesText.text = "Scan failed: $errorMessage (code: $errorCode)"
            }
        }

        bleScanner.onScanningStateChanged = { isScanning ->
            runOnUiThread {
                if (isScanning) {
                    scanButton.text = getString(R.string.scanning)
                    scanButton.isEnabled = false
                }
            }
        }
    }

    private fun appendDeviceInfo(deviceInfo: BleDeviceInfo) {
        // Extended device info is available through deviceInfo
        // The onDeviceFound callback handles simple display
        // This method can be extended to show richer device information
        //
        // Available data from deviceInfo:
        // - deviceInfo.isLikelyWearable: Boolean indicating if device is likely a wearable
        // - deviceInfo.getSignalStrength(): SignalStrength enum (EXCELLENT, GOOD, FAIR, WEAK)
        // - deviceInfo.macAddress: Device MAC address
        // - deviceInfo.rssi: Raw signal strength in dBm
        // - deviceInfo.deviceType: BLE, CLASSIC, DUAL, or UNKNOWN
        // - deviceInfo.bondState: NONE, BONDING, or BONDED
        // - deviceInfo.serviceUuids: List of advertised service UUIDs
        // - deviceInfo.manufacturerData: Map of manufacturer-specific data
    }

    private fun startBleScan() {
        // Check system state first
        val state = stateManager.getCurrentState()

        if (!state.hasBluetoothHardware) {
            Toast.makeText(this, R.string.no_bluetooth_hardware, Toast.LENGTH_LONG).show()
            return
        }

        if (!state.hasBleSupport) {
            Toast.makeText(this, R.string.no_ble_support, Toast.LENGTH_LONG).show()
            return
        }

        if (!state.isBluetoothEnabled) {
            showBluetoothDisabledAlert()
            return
        }

        if (!state.isLocationEnabled) {
            showLocationDisabledAlert()
            return
        }

        // Check permissions
        if (!permissionManager.hasAllPermissions()) {
            requestPermissions()
            return
        }

        // All good - start scanning
        devicesText.text = getString(R.string.scanning_for_devices)
        bleScanner.startScan()
    }

    private fun requestPermissions() {
        permissionManager.requestAllPermissions(object : PermissionManager.PermissionCallback {
            override fun onAllPermissionsGranted() {
                // Permissions granted, start scan
                startBleScan()
            }

            override fun onPermissionsDenied(deniedPermissions: List<String>, permanentlyDenied: Boolean) {
                if (permanentlyDenied) {
                    showPermissionDeniedPermanentlyDialog(deniedPermissions)
                } else {
                    showPermissionDeniedDialog(deniedPermissions)
                }
            }

            override fun onShouldShowRationale(permissions: List<String>, onProceed: () -> Unit) {
                showPermissionRationaleDialog(permissions, onProceed)
            }
        })
    }

    private fun showPermissionRationaleDialog(permissions: List<String>, onProceed: () -> Unit) {
        val permissionNames = permissions.joinToString(", ") {
            permissionManager.getPermissionDisplayName(it)
        }

        AlertDialog.Builder(this)
            .setTitle(R.string.permission_required_title)
            .setMessage(getString(R.string.permission_rationale_message, permissionNames))
            .setPositiveButton(R.string.grant_permission) { _, _ ->
                onProceed()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showPermissionDeniedDialog(deniedPermissions: List<String>) {
        val permissionNames = deniedPermissions.joinToString(", ") {
            permissionManager.getPermissionDisplayName(it)
        }

        AlertDialog.Builder(this)
            .setTitle(R.string.permission_denied_title)
            .setMessage(getString(R.string.permission_denied_message, permissionNames))
            .setPositiveButton(R.string.try_again) { _, _ ->
                requestPermissions()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showPermissionDeniedPermanentlyDialog(deniedPermissions: List<String>) {
        val permissionNames = deniedPermissions.joinToString(", ") {
            permissionManager.getPermissionDisplayName(it)
        }

        AlertDialog.Builder(this)
            .setTitle(R.string.permission_denied_title)
            .setMessage(getString(R.string.permission_denied_permanently_message, permissionNames))
            .setPositiveButton(R.string.open_settings) { _, _ ->
                startActivity(stateManager.openAppSettings())
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showBluetoothDisabledAlert() {
        AlertDialog.Builder(this)
            .setTitle(R.string.bluetooth_disabled_title)
            .setMessage(R.string.bluetooth_disabled_message)
            .setPositiveButton(R.string.enable_bluetooth) { _, _ ->
                startActivity(stateManager.openBluetoothSettings())
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showLocationDisabledAlert() {
        AlertDialog.Builder(this)
            .setTitle(R.string.location_disabled_title)
            .setMessage(R.string.location_disabled_message)
            .setPositiveButton(R.string.enable_location) { _, _ ->
                startActivity(stateManager.openLocationSettings())
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun updateScanButtonState(state: BluetoothStateManager.SystemState) {
        scanButton.isEnabled = state.isReadyForScanning() && !bleScanner.isCurrentlyScanning()

        state.getIssueMessage()?.let { message ->
            if (!bleScanner.isCurrentlyScanning()) {
                devicesText.text = message
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        bleScanner.stopScan()
        stateManager.unregister()
    }

    private fun navigateToLogin() {
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }

    companion object {
        private const val PREFS_NAME = "auth_prefs"
        private const val KEY_EMAIL = "email"
        private const val KEY_LOGGED_IN = "logged_in"
    }
}

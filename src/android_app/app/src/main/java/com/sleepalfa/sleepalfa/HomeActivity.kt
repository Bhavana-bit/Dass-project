package com.sleepalfa.sleepalfa

import android.bluetooth.BluetoothManager
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.sleepalfa.sleepalfa.bluetooth.BleScanner
import com.sleepalfa.sleepalfa.bluetooth.BluetoothStateManager
import com.sleepalfa.sleepalfa.permissions.PermissionManager
import com.google.firebase.auth.ktx.auth
import com.google.firebase.ktx.Firebase

class HomeActivity : AppCompatActivity() {

    private lateinit var bleScanner: BleScanner
    private lateinit var permissionManager: PermissionManager
    private lateinit var stateManager: BluetoothStateManager

    private lateinit var statusText: TextView
    private lateinit var scanButton: Button
    private lateinit var scanProgress: ProgressBar
    private lateinit var deviceAdapter: DeviceAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Using simple session check as per existing SharedPreferences logic
        val currentUser = Firebase.auth.currentUser
        if (currentUser == null) {
            navigateToLogin()
            return
        }

        setContentView(R.layout.activity_home)

        val email = currentUser.email
        val welcomeText = findViewById<TextView>(R.id.text_welcome)
        welcomeText.text = if (email.isNullOrBlank()) {
            getString(R.string.welcome_user)
        } else {
            getString(R.string.welcome_user_named, email)
        }

        val logoutButton = findViewById<Button>(R.id.button_logout)
        logoutButton.setOnClickListener {
            // Sign out from Firebase
            Firebase.auth.signOut()
            navigateToLogin()
        }


        scanButton = findViewById(R.id.btnScan)
        statusText = findViewById(R.id.txtStatus)
        scanProgress = findViewById(R.id.scanProgress)

        setupRecyclerView()

        // Initialize BLE Scanner
        val bluetoothManager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        val bluetoothAdapter = bluetoothManager.adapter

        bleScanner = BleScanner(bluetoothAdapter)
        setupBleScanner()

        // Initialize Permission Manager
        permissionManager = PermissionManager(this)
        permissionManager.initialize()

        // Initialize Bluetooth State Manager
        stateManager = BluetoothStateManager(this)
        setupStateManager()

        scanButton.setOnClickListener {
            startBleScan()
        }
    }

    private fun setupRecyclerView() {
        val rvDevices = findViewById<RecyclerView>(R.id.rvDevices)
        deviceAdapter = DeviceAdapter { device ->
            // Notify activity of selected device
            Toast.makeText(this, getString(R.string.connecting_to_device, device.getDisplayName()), Toast.LENGTH_SHORT).show()
        }
        rvDevices.layoutManager = LinearLayoutManager(this)
        rvDevices.adapter = deviceAdapter
    }

    private fun setupStateManager() {
        stateManager.setListener(object : BluetoothStateManager.StateChangeListener {
            override fun onBluetoothStateChanged(enabled: Boolean) {
                runOnUiThread {
                    if (!enabled) {
                        showBluetoothDisabledAlert()
                        if (::bleScanner.isInitialized && bleScanner.isCurrentlyScanning()) {
                            bleScanner.stopScan()
                        }
                    }
                }
            }

            override fun onLocationStateChanged(enabled: Boolean) {
                runOnUiThread {
                    if (!enabled) {
                        showLocationDisabledAlert()
                        if (::bleScanner.isInitialized && bleScanner.isCurrentlyScanning()) {
                            bleScanner.stopScan()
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
        bleScanner.configure(
            duration = 30_000L,
            wearablesOnly = false,
            allowDuplicates = false
        )

        bleScanner.onDeviceDiscovered = { deviceInfo ->
            runOnUiThread {
                deviceAdapter.addDevice(deviceInfo)
            }
        }

        bleScanner.onScanStopped = {
            runOnUiThread {
                scanButton.isEnabled = true
                scanButton.text = getString(R.string.scan_bluetooth_devices)
                scanProgress.visibility = View.GONE
                
                if (deviceAdapter.itemCount == 0) {
                    statusText.text = getString(R.string.no_devices_found)
                } else {
                    statusText.text = getString(R.string.scan_stopped)
                }
            }
        }

        bleScanner.onScanFailed = { _, errorMessage ->
            runOnUiThread {
                scanButton.isEnabled = true
                scanButton.text = getString(R.string.scan_bluetooth_devices)
                scanProgress.visibility = View.GONE
                statusText.text = getString(R.string.no_devices_found)
                Toast.makeText(this, errorMessage, Toast.LENGTH_LONG).show()
            }
        }

        bleScanner.onScanningStateChanged = { isScanning ->
            runOnUiThread {
                if (isScanning) {
                    scanButton.text = getString(R.string.scanning)
                    scanButton.isEnabled = false
                    scanProgress.visibility = View.VISIBLE
                    statusText.text = getString(R.string.scanning_for_devices)
                    statusText.visibility = View.VISIBLE
                    deviceAdapter.updateDevices(emptyList()) // Clear list for new scan
                }
            }
        }
    }

    private fun startBleScan() {
        if (!::stateManager.isInitialized) return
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

        // On Android 11 (API 30), location is REQUIRED for BLE scanning
        // On Android 12+ (API 31+), location is optional but recommended
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) {
            if (!state.isLocationEnabled) {
                showLocationDisabledAlert()
                return
            }
        }

        if (!permissionManager.hasAllPermissions()) {
            requestPermissions()
            return
        }

        if (::bleScanner.isInitialized) {
            bleScanner.startScan()
        }
    }

    private fun requestPermissions() {
        permissionManager.requestAllPermissions(object : PermissionManager.PermissionCallback {
            override fun onAllPermissionsGranted() {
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
        val permissionNames = permissions.joinToString(", ") { permissionManager.getPermissionDisplayName(it) }
        AlertDialog.Builder(this)
            .setTitle(R.string.permission_required_title)
            .setMessage(getString(R.string.permission_rationale_message, permissionNames))
            .setPositiveButton(R.string.grant_permission) { _, _ -> onProceed() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showPermissionDeniedDialog(deniedPermissions: List<String>) {
        val permissionNames = deniedPermissions.joinToString(", ") { permissionManager.getPermissionDisplayName(it) }
        AlertDialog.Builder(this)
            .setTitle(R.string.permission_denied_title)
            .setMessage(getString(R.string.permission_denied_message, permissionNames))
            .setPositiveButton(R.string.try_again) { _, _ -> requestPermissions() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showPermissionDeniedPermanentlyDialog(deniedPermissions: List<String>) {
        val permissionNames = deniedPermissions.joinToString(", ") { permissionManager.getPermissionDisplayName(it) }
        AlertDialog.Builder(this)
            .setTitle(R.string.permission_denied_title)
            .setMessage(getString(R.string.permission_denied_permanently_message, permissionNames))
            .setPositiveButton(R.string.open_settings) { _, _ -> startActivity(stateManager.openAppSettings()) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showBluetoothDisabledAlert() {
        AlertDialog.Builder(this)
            .setTitle(R.string.bluetooth_disabled_title)
            .setMessage(R.string.bluetooth_disabled_message)
            .setPositiveButton(R.string.enable_bluetooth) { _, _ -> startActivity(stateManager.openBluetoothSettings()) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showLocationDisabledAlert() {
        AlertDialog.Builder(this)
            .setTitle(R.string.location_disabled_title)
            .setMessage(R.string.location_disabled_message)
            .setPositiveButton(R.string.enable_location) { _, _ -> startActivity(stateManager.openLocationSettings()) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun updateScanButtonState(state: BluetoothStateManager.SystemState) {
        if (!::bleScanner.isInitialized) return
        scanButton.isEnabled = state.isReadyForScanning() && !bleScanner.isCurrentlyScanning()

        state.getIssueMessage()?.let { message ->
            if (!bleScanner.isCurrentlyScanning()) {
                statusText.text = message
                statusText.visibility = View.VISIBLE
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::bleScanner.isInitialized) {
            bleScanner.stopScan()
        }
        if (::stateManager.isInitialized) {
            stateManager.unregister()
        }
    }

    private fun navigateToLogin() {
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }
}
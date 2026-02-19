package com.sleepalfa.sleepalfa

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.auth.ktx.auth
import com.google.firebase.ktx.Firebase
import com.sleepalfa.sleepalfa.bluetooth.BleDeviceInfo
import com.sleepalfa.sleepalfa.bluetooth.BleGattManager
import com.sleepalfa.sleepalfa.bluetooth.BleScanner
import com.sleepalfa.sleepalfa.bluetooth.BluetoothStateManager
import com.sleepalfa.sleepalfa.data.DataLogger
import com.sleepalfa.sleepalfa.permissions.PermissionManager

class HomeActivity : AppCompatActivity() {

    // ── Bluetooth components ────────────────────────────────────────────────
    private lateinit var bleScanner: BleScanner
    private lateinit var gattManager: BleGattManager
    private lateinit var permissionManager: PermissionManager
    private lateinit var stateManager: BluetoothStateManager
    private lateinit var dataLogger: DataLogger
    private var bluetoothAdapter: BluetoothAdapter? = null

    // ── Views ───────────────────────────────────────────────────────────────
    private lateinit var statusText: TextView
    private lateinit var scanButton: Button
    private lateinit var scanProgress: ProgressBar
    private lateinit var deviceAdapter: DeviceAdapter
    private lateinit var layoutScanning: View
    private lateinit var layoutConnected: View
    private lateinit var txtConnectedDevice: TextView
    private lateinit var btnDisconnect: Button

    private var connectedDevice: BleDeviceInfo? = null

    // ── Activity-result launcher for enabling Bluetooth ─────────────────────
    private val enableBluetoothLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (bluetoothAdapter?.isEnabled == true) {
            startBleScan() // BT was enabled → retry scan
        } else {
            Toast.makeText(
                this, "Bluetooth is required to scan for devices", Toast.LENGTH_SHORT
            ).show()
        }
    }

    // ── Lifecycle ───────────────────────────────────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val currentUser = Firebase.auth.currentUser
        if (currentUser == null) { navigateToLogin(); return }

        setContentView(R.layout.activity_home)

        // Welcome
        val email = currentUser.email
        findViewById<TextView>(R.id.text_welcome).text =
            if (email.isNullOrBlank()) getString(R.string.welcome_user)
            else getString(R.string.welcome_user_named, email)

        // Logout
        findViewById<Button>(R.id.button_logout).setOnClickListener {
            Firebase.auth.signOut(); navigateToLogin()
        }

        // Bind views
        layoutScanning    = findViewById(R.id.layout_scanning)
        layoutConnected   = findViewById(R.id.layout_connected)
        txtConnectedDevice = findViewById(R.id.txtConnectedDevice)
        btnDisconnect     = findViewById(R.id.btnDisconnect)
        scanButton        = findViewById(R.id.btnScan)
        statusText        = findViewById(R.id.txtStatus)
        scanProgress      = findViewById(R.id.scanProgress)
        setupRecyclerView()

        // ── Bluetooth initialisation ────────────────────────────────────────
        val bluetoothManager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        bluetoothAdapter = bluetoothManager.adapter

        if (bluetoothAdapter == null) {
            Toast.makeText(this, getString(R.string.no_bluetooth_hardware), Toast.LENGTH_LONG).show()
            scanButton.isEnabled = false
            return
        }

        bleScanner  = BleScanner(this, bluetoothAdapter!!)
        gattManager = BleGattManager(this, bluetoothAdapter!!)
        dataLogger  = DataLogger(this)
        setupBleScanner()
        setupGattManager()

        permissionManager = PermissionManager(this)
        permissionManager.initialize()

        stateManager = BluetoothStateManager(this)
        setupStateManager()

        scanButton.setOnClickListener    { startBleScan() }
        btnDisconnect.setOnClickListener { gattManager.disconnect() }

        updateUiForConnectionState(BleGattManager.ConnectionState.DISCONNECTED)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::bleScanner.isInitialized)  bleScanner.stopScan()
        if (::gattManager.isInitialized) gattManager.destroy()
        if (::stateManager.isInitialized) stateManager.unregister()
    }

    // ── RecyclerView ────────────────────────────────────────────────────────

    private fun setupRecyclerView() {
        val rv = findViewById<RecyclerView>(R.id.rvDevices)
        deviceAdapter = DeviceAdapter { device -> onDeviceSelected(device) }
        rv.layoutManager = LinearLayoutManager(this)
        rv.adapter = deviceAdapter
    }

    // ── Device connection flow ──────────────────────────────────────────────
    //
    // Performed before every connection:
    //   1. Already-connected guard
    //   2. Bluetooth-enabled check (could have been turned off since scan)
    //   3. BLUETOOTH_CONNECT permission re-verification (API 31 +)
    //   4. Initiate GATT connection via BleGattManager
    //

    private fun onDeviceSelected(device: BleDeviceInfo) {
        // 1. Already connected to this device?
        if (connectedDevice?.macAddress == device.macAddress && gattManager.isConnected()) {
            Toast.makeText(
                this, "Already connected to ${device.getDisplayName()}", Toast.LENGTH_SHORT
            ).show()
            return
        }

        // Disconnect from a different device first
        if (gattManager.isConnected()) gattManager.disconnect()

        // 2. Bluetooth still on?
        if (bluetoothAdapter?.isEnabled != true) {
            showBluetoothDisabledAlert(); return
        }

        // 3. BLUETOOTH_CONNECT permission present? (API 31+)
        if (!permissionManager.hasBluetoothConnectPermission()) {
            permissionManager.requestAllPermissions(object : PermissionManager.PermissionCallback {
                override fun onAllPermissionsGranted() { onDeviceSelected(device) }
                override fun onPermissionsDenied(
                    deniedPermissions: List<String>, permanentlyDenied: Boolean
                ) {
                    if (permanentlyDenied) showPermissionPermanentlyDeniedDialog(deniedPermissions)
                    else Toast.makeText(
                        this@HomeActivity,
                        "Bluetooth connect permission is required", Toast.LENGTH_SHORT
                    ).show()
                }
                override fun onShouldShowRationale(
                    permissions: List<String>, onProceed: () -> Unit
                ) { showPermissionRationaleDialog(permissions, onProceed) }
            })
            return
        }

        // 4. All preconditions passed — initiate
        connectedDevice = device
        bleScanner.stopScan()
        statusText.text = getString(R.string.connecting_to_device, device.getDisplayName())
        statusText.visibility = View.VISIBLE
        scanProgress.visibility = View.VISIBLE
        scanButton.isEnabled = false

        if (!gattManager.connectDevice(device)) {
            statusText.text = "Failed to start connection"
            scanProgress.visibility = View.GONE
            scanButton.isEnabled = true
            connectedDevice = null
        }
    }

    // ── GATT manager callbacks ──────────────────────────────────────────────

    private fun setupGattManager() {
        gattManager.onConnectionStateChanged = { state, reason ->
            runOnUiThread {
                updateUiForConnectionState(state)
                when (state) {
                    BleGattManager.ConnectionState.CONNECTING ->
                        statusText.text = "Connecting to ${connectedDevice?.getDisplayName()}…"
                    BleGattManager.ConnectionState.BONDING ->
                        statusText.text = "Pairing… Please accept the pairing request"
                    BleGattManager.ConnectionState.DISCOVERING_SERVICES ->
                        statusText.text = "Discovering services…"
                    BleGattManager.ConnectionState.CONNECTED -> {
                        txtConnectedDevice.text =
                            connectedDevice?.getDisplayName() ?: "Unknown Device"
                        Toast.makeText(this, "Connected", Toast.LENGTH_SHORT).show()
                        dataLogger.startNewSession(
                            connectedDevice?.getDisplayName() ?: "Unknown",
                            connectedDevice?.macAddress ?: "XX:XX:XX:XX:XX:XX"
                        )
                    }
                    BleGattManager.ConnectionState.DISCONNECTED -> {
                        connectedDevice = null
                        dataLogger.endSession()
                        val msg = reason ?: "Disconnected"
                        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                        scanProgress.visibility = View.GONE
                        if (::stateManager.isInitialized)
                            scanButton.isEnabled =
                                stateManager.getCurrentState().isReadyForScanning()
                    }
                    BleGattManager.ConnectionState.DISCONNECTING -> { /* transitional */ }
                }
            }
        }

        gattManager.onBondStateChanged = { bondState ->
            runOnUiThread {
                when (bondState) {
                    BleDeviceInfo.BondState.BONDING ->
                        statusText.text = "Pairing… Please accept the pairing request"
                    BleDeviceInfo.BondState.BONDED ->
                        statusText.text = "Paired. Connecting…"
                    BleDeviceInfo.BondState.NONE -> { /* handled by connection callback */ }
                }
            }
        }

        gattManager.onServiceDiscovered = { uuids ->
            runOnUiThread { dataLogger.logMessage("Services discovered: ${uuids.size}") }
        }
        gattManager.onCharacteristicChanged = { uuid, data ->
            dataLogger.logCharacteristicData(uuid, data)
        }
        gattManager.onCharacteristicRead = { uuid, data ->
            dataLogger.logCharacteristicData(uuid, data)
        }
        gattManager.onError = { error ->
            runOnUiThread { dataLogger.logError(error) }
        }
    }

    // ── UI helpers ──────────────────────────────────────────────────────────

    private fun updateUiForConnectionState(state: BleGattManager.ConnectionState) {
        when (state) {
            BleGattManager.ConnectionState.CONNECTED -> {
                layoutScanning.visibility  = View.GONE
                layoutConnected.visibility = View.VISIBLE
            }
            BleGattManager.ConnectionState.DISCONNECTED -> {
                layoutScanning.visibility  = View.VISIBLE
                layoutConnected.visibility = View.GONE
                statusText.text = getString(R.string.no_devices_found)
            }
            else -> {
                // CONNECTING / BONDING / DISCOVERING — keep scanning layout visible
                layoutScanning.visibility  = View.VISIBLE
                layoutConnected.visibility = View.GONE
            }
        }
    }

    // ── BLE scanner callbacks ───────────────────────────────────────────────

    private fun setupBleScanner() {
        bleScanner.configure(duration = 30_000L)
        bleScanner.onDeviceDiscovered = { deviceInfo ->
            runOnUiThread { deviceAdapter.addDevice(deviceInfo) }
        }
        bleScanner.onScanStopped = {
            runOnUiThread {
                scanButton.isEnabled = true
                scanButton.text = getString(R.string.scan_bluetooth_devices)
                scanProgress.visibility = View.GONE
                if (deviceAdapter.itemCount == 0)
                    statusText.text = getString(R.string.no_devices_found)
            }
        }
        bleScanner.onScanningStateChanged = { isScanning ->
            runOnUiThread {
                if (isScanning) {
                    scanButton.text = getString(R.string.scanning)
                    scanButton.isEnabled = false
                    scanProgress.visibility = View.VISIBLE
                    statusText.text = getString(R.string.scanning_for_devices)
                    deviceAdapter.updateDevices(emptyList())
                }
            }
        }
    }

    // ── Scan initiation with all precondition checks ────────────────────────
    //
    // Order of checks:
    //   1. BT hardware present
    //   2. BT adapter enabled (prompt to enable if not)
    //   3. Location enabled   (required on API 30; optional on 31+)
    //   4. Runtime permissions granted
    //   5. Start scan
    //

    private fun startBleScan() {
        if (!::stateManager.isInitialized) return
        val state = stateManager.getCurrentState()

        // 1. Hardware
        if (!state.hasBluetoothHardware || !state.hasBleSupport) {
            Toast.makeText(this, getString(R.string.no_ble_support), Toast.LENGTH_LONG).show()
            return
        }

        // 2. Bluetooth enabled
        if (!state.isBluetoothEnabled) { promptEnableBluetooth(); return }

        // 3. Location (required on API 30 for BLE scan, optional on 31+)
        if (!state.isLocationEnabled && Build.VERSION.SDK_INT <= Build.VERSION_CODES.R) {
            showLocationDisabledAlert(); return
        }

        // 4. Permissions
        if (!permissionManager.hasAllPermissions()) {
            permissionManager.requestAllPermissions(object : PermissionManager.PermissionCallback {
                override fun onAllPermissionsGranted() { startBleScan() }
                override fun onPermissionsDenied(
                    deniedPermissions: List<String>, permanentlyDenied: Boolean
                ) {
                    if (permanentlyDenied) showPermissionPermanentlyDeniedDialog(deniedPermissions)
                    else Toast.makeText(
                        this@HomeActivity,
                        "Permissions are required to scan for devices", Toast.LENGTH_SHORT
                    ).show()
                }
                override fun onShouldShowRationale(
                    permissions: List<String>, onProceed: () -> Unit
                ) { showPermissionRationaleDialog(permissions, onProceed) }
            })
            return
        }

        // 5. Start
        bleScanner.startScan()
    }

    // ── Bluetooth enable prompt ─────────────────────────────────────────────

    private fun promptEnableBluetooth() {
        // API 31+ needs BLUETOOTH_CONNECT to launch the system enable dialog
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !permissionManager.hasBluetoothConnectPermission()
        ) {
            permissionManager.requestAllPermissions(object : PermissionManager.PermissionCallback {
                override fun onAllPermissionsGranted() { promptEnableBluetooth() }
                override fun onPermissionsDenied(deniedPermissions: List<String>, permanentlyDenied: Boolean) {
                    showBluetoothDisabledAlert()
                }
                override fun onShouldShowRationale(permissions: List<String>, onProceed: () -> Unit) {
                    showPermissionRationaleDialog(permissions, onProceed)
                }
            })
            return
        }
        try {
            enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        } catch (_: SecurityException) {
            showBluetoothDisabledAlert()
        }
    }

    // ── Alert dialogs ───────────────────────────────────────────────────────

    private fun showBluetoothDisabledAlert() {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.bluetooth_disabled_title))
            .setMessage(getString(R.string.bluetooth_disabled_message))
            .setPositiveButton(getString(R.string.enable_bluetooth)) { _, _ ->
                promptEnableBluetooth()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showLocationDisabledAlert() {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.location_disabled_title))
            .setMessage(getString(R.string.location_disabled_message))
            .setPositiveButton(getString(R.string.enable_location)) { _, _ ->
                startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showPermissionRationaleDialog(
        permissions: List<String>, onProceed: () -> Unit
    ) {
        val names = permissions.joinToString("\n") {
            "• ${permissionManager.getPermissionDisplayName(it)}"
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.permission_required_title))
            .setMessage(getString(R.string.permission_rationale_message, names))
            .setPositiveButton(getString(R.string.grant_permission)) { _, _ -> onProceed() }
            .setNegativeButton(getString(R.string.cancel), null)
            .setCancelable(false)
            .show()
    }

    private fun showPermissionPermanentlyDeniedDialog(deniedPermissions: List<String>) {
        val names = deniedPermissions.joinToString("\n") {
            "• ${permissionManager.getPermissionDisplayName(it)}"
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.permission_denied_title))
            .setMessage(getString(R.string.permission_denied_permanently_message, names))
            .setPositiveButton(getString(R.string.open_settings)) { _, _ ->
                startActivity(stateManager.openAppSettings())
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    // ── State manager ───────────────────────────────────────────────────────

    private fun setupStateManager() {
        stateManager.setListener(object : BluetoothStateManager.StateChangeListener {
            override fun onBluetoothStateChanged(enabled: Boolean) {
                runOnUiThread {
                    if (!enabled) {
                        if (::bleScanner.isInitialized && bleScanner.isCurrentlyScanning())
                            bleScanner.stopScan()
                        // Connection abort is handled by BleGattManager's own receiver
                        if (::gattManager.isInitialized && !gattManager.isConnected())
                            showBluetoothDisabledAlert()
                    }
                }
            }

            override fun onLocationStateChanged(enabled: Boolean) {
                runOnUiThread {
                    if (!enabled && Build.VERSION.SDK_INT <= Build.VERSION_CODES.R) {
                        if (::bleScanner.isInitialized && bleScanner.isCurrentlyScanning())
                            bleScanner.stopScan()
                        showLocationDisabledAlert()
                    }
                }
            }

            override fun onStateChanged(state: BluetoothStateManager.SystemState) {
                runOnUiThread { updateScanButtonState(state) }
            }
        })
        stateManager.register()
    }

    private fun updateScanButtonState(state: BluetoothStateManager.SystemState) {
        if (!::bleScanner.isInitialized || !::gattManager.isInitialized) return
        scanButton.isEnabled = state.isReadyForScanning() &&
                !bleScanner.isCurrentlyScanning() &&
                gattManager.getConnectionState() == BleGattManager.ConnectionState.DISCONNECTED
    }

    // ── Navigation ──────────────────────────────────────────────────────────

    private fun navigateToLogin() {
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }
}

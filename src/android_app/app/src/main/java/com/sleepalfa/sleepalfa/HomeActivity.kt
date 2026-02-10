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
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.sleepalfa.sleepalfa.bluetooth.BleScanner
import com.sleepalfa.sleepalfa.bluetooth.BleDeviceInfo
import com.sleepalfa.sleepalfa.bluetooth.BleGattManager
import com.sleepalfa.sleepalfa.bluetooth.BluetoothStateManager
import com.sleepalfa.sleepalfa.permissions.PermissionManager
import com.sleepalfa.sleepalfa.data.DataLogger
import com.google.firebase.auth.ktx.auth
import com.google.firebase.ktx.Firebase

class HomeActivity : AppCompatActivity() {

    private lateinit var bleScanner: BleScanner
    private lateinit var gattManager: BleGattManager
    private lateinit var permissionManager: PermissionManager
    private lateinit var stateManager: BluetoothStateManager
    private lateinit var dataLogger: DataLogger

    private lateinit var statusText: TextView
    private lateinit var scanButton: Button
    private lateinit var scanProgress: ProgressBar
    private lateinit var deviceAdapter: DeviceAdapter
    
    private lateinit var layoutScanning: View
    private lateinit var layoutConnected: View
    private lateinit var txtConnectedDevice: TextView
    private lateinit var btnDisconnect: Button

    private var connectedDevice: BleDeviceInfo? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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
            Firebase.auth.signOut()
            navigateToLogin()
        }

        layoutScanning = findViewById(R.id.layout_scanning)
        layoutConnected = findViewById(R.id.layout_connected)
        txtConnectedDevice = findViewById(R.id.txtConnectedDevice)
        btnDisconnect = findViewById(R.id.btnDisconnect)

        scanButton = findViewById(R.id.btnScan)
        statusText = findViewById(R.id.txtStatus)
        scanProgress = findViewById(R.id.scanProgress)

        setupRecyclerView()

        val bluetoothManager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        val bluetoothAdapter = bluetoothManager.adapter

        bleScanner = BleScanner(bluetoothAdapter)
        gattManager = BleGattManager(this, bluetoothAdapter)
        dataLogger = DataLogger(this)
        setupBleScanner()
        setupGattManager()

        permissionManager = PermissionManager(this)
        permissionManager.initialize()

        stateManager = BluetoothStateManager(this)
        setupStateManager()

        scanButton.setOnClickListener {
            startBleScan()
        }

        btnDisconnect.setOnClickListener {
            gattManager.disconnect()
        }
        
        updateUiState(false)
    }

    private fun setupRecyclerView() {
        val rvDevices = findViewById<RecyclerView>(R.id.rvDevices)
        deviceAdapter = DeviceAdapter { device ->
            connectToDevice(device)
        }
        rvDevices.layoutManager = LinearLayoutManager(this)
        rvDevices.adapter = deviceAdapter
    }

    private fun connectToDevice(device: BleDeviceInfo) {
        if (connectedDevice?.macAddress == device.macAddress) {
            Toast.makeText(this, "Already connected to ${device.getDisplayName()}", Toast.LENGTH_SHORT).show()
            return
        }

        if (connectedDevice != null) {
            gattManager.disconnect()
        }

        connectedDevice = device
        bleScanner.stopScan()
        statusText.text = "Connecting to ${device.getDisplayName()}..."
        statusText.visibility = View.VISIBLE

        val connected = gattManager.connectDevice(device)
        if (!connected) {
            Toast.makeText(this, "Failed to initiate connection", Toast.LENGTH_SHORT).show()
            connectedDevice = null
        }
    }

    private fun setupGattManager() {
        gattManager.onConnectionStateChanged = { isConnected, _ ->
            runOnUiThread {
                updateUiState(isConnected)
                if (isConnected) {
                    txtConnectedDevice.text = connectedDevice?.getDisplayName() ?: "Unknown Device"
                    Toast.makeText(this, "Connected", Toast.LENGTH_SHORT).show()
                    dataLogger.startNewSession(
                        connectedDevice?.getDisplayName() ?: "Unknown",
                        connectedDevice?.macAddress ?: "XX:XX:XX:XX:XX:XX"
                    )
                } else {
                    connectedDevice = null
                    dataLogger.endSession()
                    Toast.makeText(this, "Disconnected", Toast.LENGTH_SHORT).show()
                }
            }
        }

        gattManager.onServiceDiscovered = { serviceUuids ->
            runOnUiThread {
                dataLogger.logMessage("Services discovered: ${serviceUuids.size}")
            }
        }

        gattManager.onCharacteristicChanged = { uuid, data ->
            dataLogger.logCharacteristicData(uuid, data)
        }

        gattManager.onCharacteristicRead = { uuid, data ->
            dataLogger.logCharacteristicData(uuid, data)
        }

        gattManager.onError = { error ->
            runOnUiThread {
                dataLogger.logError(error)
                Toast.makeText(this, "Error: $error", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun updateUiState(isConnected: Boolean) {
        if (isConnected) {
            layoutScanning.visibility = View.GONE
            layoutConnected.visibility = View.VISIBLE
        } else {
            layoutScanning.visibility = View.VISIBLE
            layoutConnected.visibility = View.GONE
            statusText.text = getString(R.string.no_devices_found)
        }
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
        bleScanner.configure(duration = 30_000L)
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

    private fun startBleScan() {
        if (!::stateManager.isInitialized) return
        val state = stateManager.getCurrentState()
        if (!state.isBluetoothEnabled || !state.isLocationEnabled) {
            Toast.makeText(this, state.getIssueMessage(), Toast.LENGTH_SHORT).show()
            return
        }
        if (!permissionManager.hasAllPermissions()) {
            permissionManager.requestAllPermissions(object : PermissionManager.PermissionCallback {
                override fun onAllPermissionsGranted() { startBleScan() }
                override fun onPermissionsDenied(deniedPermissions: List<String>, permanentlyDenied: Boolean) {}
                override fun onShouldShowRationale(permissions: List<String>, onProceed: () -> Unit) {}
            })
            return
        }
        bleScanner.startScan()
    }

    private fun showBluetoothDisabledAlert() {}
    private fun showLocationDisabledAlert() {}

    private fun updateScanButtonState(state: BluetoothStateManager.SystemState) {
        if (!::bleScanner.isInitialized) return
        scanButton.isEnabled = state.isReadyForScanning() && !bleScanner.isCurrentlyScanning()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::bleScanner.isInitialized) bleScanner.stopScan()
        if (::gattManager.isInitialized) gattManager.disconnect()
        if (::stateManager.isInitialized) stateManager.unregister()
    }

    private fun navigateToLogin() {
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }
}

package com.sleepalfa.sleepalfa

import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.sleepalfa.sleepalfa.bluetooth.BleDeviceInfo
import com.sleepalfa.sleepalfa.bluetooth.BleGattManager
import com.sleepalfa.sleepalfa.bluetooth.BleScanner
import com.sleepalfa.sleepalfa.bluetooth.BluetoothStateManager
import com.sleepalfa.sleepalfa.bluetooth.DeviceFilterManager
import com.sleepalfa.sleepalfa.data.DataLogger

/**
 * ViewModel that owns all Bluetooth-related state so it survives
 * fragment navigation and configuration changes.
 *
 * Scoped to [MainActivity] so every fragment shares the same instance.
 */
class BluetoothViewModel(application: Application) : AndroidViewModel(application) {

    // ── Bluetooth components ────────────────────────────────────────────────
    var bleScanner: BleScanner? = null
        private set
    var gattManager: BleGattManager? = null
        private set
    var stateManager: BluetoothStateManager? = null
        private set
    var dataLogger: DataLogger? = null
        private set
    var bluetoothAdapter: BluetoothAdapter? = null
        private set

    val filterManager = DeviceFilterManager()

    // ── Observable state ────────────────────────────────────────────────────

    private val _scannedDevices = MutableLiveData<List<BleDeviceInfo>>(emptyList())
    val scannedDevices: LiveData<List<BleDeviceInfo>> = _scannedDevices

    private val _connectionState = MutableLiveData(BleGattManager.ConnectionState.DISCONNECTED)
    val connectionState: LiveData<BleGattManager.ConnectionState> = _connectionState

    private val _connectedDevice = MutableLiveData<BleDeviceInfo?>(null)
    val connectedDevice: LiveData<BleDeviceInfo?> = _connectedDevice

    private val _isScanning = MutableLiveData(false)
    val isScanning: LiveData<Boolean> = _isScanning

    private val _statusMessage = MutableLiveData("No devices found yet")
    val statusMessage: LiveData<String> = _statusMessage

    private val _bluetoothReady = MutableLiveData(false)
    val bluetoothReady: LiveData<Boolean> = _bluetoothReady

    private val _systemState = MutableLiveData<BluetoothStateManager.SystemState?>(null)
    val systemState: LiveData<BluetoothStateManager.SystemState?> = _systemState

    // Raw device list for the adapter
    private val rawDevices = mutableListOf<BleDeviceInfo>()

    /** When true, a BLE disconnect is intentional for data sync; device info is preserved. */
    @Volatile
    var isSyncDisconnect = false

    private var isInitialized = false

    // ── Initialization ──────────────────────────────────────────────────────

    /**
     * Initialize Bluetooth components. Must be called from an Activity context
     * because BleScanner/BleGattManager need it. Safe to call multiple times.
     */
    fun initialize(activityContext: Context) {
        if (isInitialized) return
        val ctx = getApplication<Application>()

        val bluetoothManager = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        bluetoothAdapter = bluetoothManager?.adapter

        if (bluetoothAdapter == null) {
            _bluetoothReady.value = false
            return
        }

        bleScanner = BleScanner(activityContext, bluetoothAdapter!!)
        gattManager = BleGattManager(activityContext, bluetoothAdapter!!)
        dataLogger = DataLogger(ctx)
        stateManager = BluetoothStateManager(ctx)

        setupBleScanner()
        setupGattManager()
        setupStateManager()

        _bluetoothReady.value = true
        isInitialized = true
    }

    // ── Scanner wiring ──────────────────────────────────────────────────────

    private fun setupBleScanner() {
        val scanner = bleScanner ?: return
        scanner.configure(duration = 30_000L)

        scanner.onDeviceDiscovered = { deviceInfo ->
            val existingIndex = rawDevices.indexOfFirst { it.macAddress == deviceInfo.macAddress }
            if (existingIndex != -1) {
                rawDevices[existingIndex] = deviceInfo
            } else {
                rawDevices.add(deviceInfo)
            }
            _scannedDevices.postValue(ArrayList(rawDevices))
        }

        scanner.onScanStopped = {
            _isScanning.postValue(false)
            if (rawDevices.isEmpty()) {
                _statusMessage.postValue("No devices found")
            }
        }

        scanner.onScanningStateChanged = { scanning ->
            _isScanning.postValue(scanning)
            if (scanning) {
                rawDevices.clear()
                _scannedDevices.postValue(emptyList())
                _statusMessage.postValue("Scanning for BLE devices…")
            }
        }
    }

    // ── GATT wiring ─────────────────────────────────────────────────────────

    private fun setupGattManager() {
        val gatt = gattManager ?: return

        gatt.onConnectionStateChanged = { state, reason ->
            _connectionState.postValue(state)
            when (state) {
                BleGattManager.ConnectionState.CONNECTING ->
                    _statusMessage.postValue("Connecting to ${_connectedDevice.value?.getDisplayName()}…")
                BleGattManager.ConnectionState.BONDING ->
                    _statusMessage.postValue("Pairing… Please accept the pairing request")
                BleGattManager.ConnectionState.DISCOVERING_SERVICES ->
                    _statusMessage.postValue("Discovering services…")
                BleGattManager.ConnectionState.CONNECTED -> {
                    _statusMessage.postValue("Connected to ${_connectedDevice.value?.getDisplayName()}")
                    dataLogger?.startNewSession(
                        _connectedDevice.value?.getDisplayName() ?: "Unknown",
                        _connectedDevice.value?.macAddress ?: "XX:XX:XX:XX:XX:XX"
                    )
                }
                BleGattManager.ConnectionState.DISCONNECTED -> {
                    if (!isSyncDisconnect) {
                        _connectedDevice.postValue(null)
                    }
                    dataLogger?.endSession()
                    _statusMessage.postValue(reason ?: "Disconnected")
                }
                BleGattManager.ConnectionState.DISCONNECTING -> { /* transitional */ }
            }
        }

        gatt.onServiceDiscovered = { uuids ->
            dataLogger?.logMessage("Services discovered: ${uuids.size}")
        }
        gatt.onCharacteristicChanged = { uuid, data ->
            dataLogger?.logCharacteristicData(uuid, data)
        }
        gatt.onCharacteristicRead = { uuid, data ->
            dataLogger?.logCharacteristicData(uuid, data)
        }
        gatt.onError = { error ->
            dataLogger?.logError(error)
        }
    }

    // ── State manager wiring ────────────────────────────────────────────────

    private fun setupStateManager() {
        val sm = stateManager ?: return
        sm.setListener(object : BluetoothStateManager.StateChangeListener {
            override fun onBluetoothStateChanged(enabled: Boolean) {
                if (!enabled) {
                    bleScanner?.let { if (it.isCurrentlyScanning()) it.stopScan() }
                }
            }

            override fun onLocationStateChanged(enabled: Boolean) {
                // handled by systemState LiveData
            }

            override fun onStateChanged(state: BluetoothStateManager.SystemState) {
                _systemState.postValue(state)
            }
        })
        sm.register()
    }

    // ── Public actions for fragments ────────────────────────────────────────

    fun startScan() {
        bleScanner?.startScan()
    }

    fun stopScan() {
        bleScanner?.stopScan()
    }

    fun connectDevice(device: BleDeviceInfo): Boolean {
        // Disconnect from previous device if any
        if (gattManager?.isConnected() == true) {
            gattManager?.disconnect()
        }
        bleScanner?.stopScan()
        _connectedDevice.value = device
        _statusMessage.value = "Connecting to ${device.getDisplayName()}…"
        return gattManager?.connectDevice(device) ?: false
    }

    fun disconnect() {
        gattManager?.disconnect()
    }

    fun isCurrentlyScanning(): Boolean = bleScanner?.isCurrentlyScanning() == true

    fun getCurrentSystemState(): BluetoothStateManager.SystemState? = stateManager?.getCurrentState()

    // ── Cleanup ─────────────────────────────────────────────────────────────

    override fun onCleared() {
        super.onCleared()
        bleScanner?.stopScan()
        gattManager?.destroy()
        stateManager?.unregister()
    }
}

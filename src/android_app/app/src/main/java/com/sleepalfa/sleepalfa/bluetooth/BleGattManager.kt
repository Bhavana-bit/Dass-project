package com.sleepalfa.sleepalfa.bluetooth

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import java.util.UUID

/**
 * BleGattManager handles BLE GATT connections with comprehensive edge-case
 * handling for Android 11 (API 30) through Android 16 (API 36).
 *
 * Features:
 * - Pre-connection permission verification per API level
 *   • API 30: BLUETOOTH / BLUETOOTH_ADMIN (install-time, auto-granted)
 *   • API 31-36: BLUETOOTH_CONNECT runtime permission
 * - Bluetooth adapter state monitoring during connection
 *   (detects user turning BT off mid-pairing and aborts cleanly)
 * - Bond state monitoring via ACTION_BOND_STATE_CHANGED
 *   (detects pairing failure, cancellation, or rejection)
 * - Connection timeout (30 s default) covering CONNECTING → CONNECTED
 * - Automatic retry on GATT error 133 (common Android BLE stack bug)
 *   with exponential back-off (500 ms, 1 000 ms, 1 500 ms)
 * - Graceful resource cleanup on every failure path
 * - API-level-appropriate descriptor writes
 *   (API 33+ writeDescriptor(descriptor, value) vs legacy descriptor.value)
 * - Serialised descriptor-write queue (BLE allows one at a time)
 * - Dual GATT callback overrides for API < 33 and API 33+
 */
class BleGattManager(
    private val context: Context,
    private val bluetoothAdapter: BluetoothAdapter
) {
    companion object {
        private const val TAG = "BleGattManager"
        private const val GATT_ERROR_133 = 133
        private const val MAX_RETRIES = 3
        private const val CONNECTION_TIMEOUT_MS = 30_000L
        private const val SERVICE_DISCOVERY_DELAY_MS = 600L
        private val CCCD_UUID: UUID =
            UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }

    // ── Connection lifecycle states ─────────────────────────────────────────
    enum class ConnectionState {
        DISCONNECTED,
        CONNECTING,
        BONDING,
        DISCOVERING_SERVICES,
        CONNECTED,
        DISCONNECTING
    }

    // ── Internal state ──────────────────────────────────────────────────────
    private var gatt: BluetoothGatt? = null
    @Volatile private var connectionState = ConnectionState.DISCONNECTED
    private var currentDevice: BleDeviceInfo? = null
    private var retryCount = 0
    private val handler = Handler(Looper.getMainLooper())

    // Broadcast receivers registered during an active connection attempt
    private var bluetoothStateReceiver: BroadcastReceiver? = null
    private var bondStateReceiver: BroadcastReceiver? = null

    // BLE allows only one outstanding descriptor write at a time
    private val pendingDescriptorWrites =
        mutableListOf<Pair<BluetoothGattDescriptor, ByteArray>>()
    private var isWritingDescriptor = false

    // ── Public callbacks ────────────────────────────────────────────────────
    /** Fired on every state transition. Second parameter is an optional reason / error. */
    var onConnectionStateChanged: ((ConnectionState, String?) -> Unit)? = null
    var onCharacteristicRead: ((String, ByteArray) -> Unit)? = null
    var onCharacteristicChanged: ((String, ByteArray) -> Unit)? = null
    var onServiceDiscovered: ((List<String>) -> Unit)? = null
    var onError: ((String) -> Unit)? = null
    /** Fired when the bond (pairing) state changes for the target device. */
    var onBondStateChanged: ((BleDeviceInfo.BondState) -> Unit)? = null

    // ── Permission helpers ──────────────────────────────────────────────────

    /**
     * API 31+ requires BLUETOOTH_CONNECT at runtime.
     * API 30 has BLUETOOTH granted at install time.
     */
    private fun hasConnectPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        else true

    private fun isBluetoothEnabled(): Boolean = bluetoothAdapter.isEnabled

    // ── Public API ──────────────────────────────────────────────────────────

    /**
     * Start a GATT connection to [device].
     *
     * Pre-flight checks performed before any BLE call:
     * 1. Bluetooth adapter is enabled
     * 2. BLUETOOTH_CONNECT permission granted (API 31 +)
     * 3. Previous connection (if any) is torn down
     *
     * @return `true` if a connection attempt was initiated.
     */
    fun connectDevice(device: BleDeviceInfo): Boolean {
        if (!isBluetoothEnabled()) {
            notifyError("Bluetooth is disabled. Please enable Bluetooth.")
            return false
        }
        if (!hasConnectPermission()) {
            notifyError("Bluetooth connect permission is required.")
            return false
        }
        // Tear down existing connection
        if (connectionState != ConnectionState.DISCONNECTED) {
            disconnectInternal(notify = false)
        }

        currentDevice = device
        retryCount = 0
        updateState(ConnectionState.CONNECTING, null)

        // Monitor Bluetooth adapter & bond state while connecting
        registerBluetoothStateReceiver()
        registerBondStateReceiver()
        startConnectionTimeout()

        return attemptConnection(device)
    }

    /** Gracefully disconnect and clean up all resources. */
    fun disconnect() = disconnectInternal(notify = true)

    fun getConnectionState(): ConnectionState = connectionState
    fun isConnected(): Boolean = connectionState == ConnectionState.CONNECTED
    fun getCurrentDevice(): BleDeviceInfo? = currentDevice

    /** Release all resources. Call in Activity.onDestroy(). */
    fun destroy() {
        disconnectInternal(notify = false)
        handler.removeCallbacksAndMessages(null)
    }

    // ── Read / Notification public methods ──────────────────────────────────

    @Suppress("MissingPermission")
    fun readCharacteristic(characteristicUuid: String) {
        if (!guardConnected("readCharacteristic")) return
        val c = findCharacteristic(characteristicUuid)
        if (c != null) {
            try { gatt?.readCharacteristic(c) }
            catch (e: SecurityException) {
                notifyError("Permission error reading characteristic: ${e.message}")
            }
        } else {
            Log.w(TAG, "Characteristic $characteristicUuid not found")
        }
    }

    fun enableNotifications(characteristicUuid: String) {
        if (!guardConnected("enableNotifications")) return
        findCharacteristic(characteristicUuid)?.let {
            setCharacteristicNotification(it, byteArrayOf(0x01, 0x00))
        }
    }

    fun enableIndications(characteristicUuid: String) {
        if (!guardConnected("enableIndications")) return
        findCharacteristic(characteristicUuid)?.let {
            setCharacteristicNotification(it, byteArrayOf(0x02, 0x00))
        }
    }

    // ── Internal connection logic ───────────────────────────────────────────

    @Suppress("MissingPermission")
    private fun attemptConnection(device: BleDeviceInfo): Boolean {
        // Double-check right before the BLE call
        if (!isBluetoothEnabled()) {
            handleConnectionFailure("Bluetooth was disabled before connection could start")
            return false
        }
        if (!hasConnectPermission()) {
            handleConnectionFailure("Bluetooth connect permission was revoked")
            return false
        }
        return try {
            val btDevice = bluetoothAdapter.getRemoteDevice(device.macAddress)
            Log.d(TAG, "Connecting to ${device.getDisplayName()} " +
                    "(${device.macAddress}), attempt ${retryCount + 1}")
            gatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                btDevice.connectGatt(
                    context, false, gattCallback, BluetoothDevice.TRANSPORT_LE
                )
            } else {
                btDevice.connectGatt(context, false, gattCallback)
            }
            gatt != null
        } catch (e: SecurityException) {
            handleConnectionFailure("Security exception: ${e.message}"); false
        } catch (e: IllegalArgumentException) {
            handleConnectionFailure("Invalid device address: ${device.macAddress}"); false
        }
    }

    /** Retry after GATT error 133 with linear back-off. */
    private fun retryConnection() {
        retryCount++
        if (retryCount > MAX_RETRIES) {
            handleConnectionFailure(
                "Connection failed after $MAX_RETRIES retries (GATT error 133)"
            )
            return
        }
        val delayMs = retryCount * 500L
        Log.d(TAG, "Retry $retryCount/$MAX_RETRIES in ${delayMs}ms")
        safeCloseGatt()
        handler.postDelayed({
            val dev = currentDevice
            if (dev != null && connectionState == ConnectionState.CONNECTING) {
                attemptConnection(dev)
            }
        }, delayMs)
    }

    /** Terminal failure — tear everything down and notify the caller. */
    private fun handleConnectionFailure(reason: String) {
        Log.e(TAG, "Connection failure: $reason")
        cancelConnectionTimeout()
        unregisterReceivers()
        safeCloseGatt()
        connectionState = ConnectionState.DISCONNECTED
        currentDevice = null
        onConnectionStateChanged?.invoke(ConnectionState.DISCONNECTED, reason)
        onError?.invoke(reason)
    }

    private fun disconnectInternal(notify: Boolean) {
        connectionState = ConnectionState.DISCONNECTING
        cancelConnectionTimeout()
        unregisterReceivers()
        pendingDescriptorWrites.clear()
        isWritingDescriptor = false
        try {
            if (hasConnectPermission()) {
                @Suppress("MissingPermission") gatt?.disconnect()
            }
        } catch (_: SecurityException) { }
        safeCloseGatt()
        connectionState = ConnectionState.DISCONNECTED
        currentDevice = null
        if (notify) onConnectionStateChanged?.invoke(ConnectionState.DISCONNECTED, null)
    }

    private fun safeCloseGatt() {
        try { gatt?.close() } catch (_: Exception) { }
        gatt = null
    }

    // ── Connection timeout ──────────────────────────────────────────────────

    private val connectionTimeoutRunnable = Runnable {
        if (connectionState in listOf(
                ConnectionState.CONNECTING,
                ConnectionState.DISCOVERING_SERVICES,
                ConnectionState.BONDING)
        ) {
            handleConnectionFailure(
                "Connection timed out after ${CONNECTION_TIMEOUT_MS / 1000}s"
            )
        }
    }

    private fun startConnectionTimeout() {
        handler.removeCallbacks(connectionTimeoutRunnable)
        handler.postDelayed(connectionTimeoutRunnable, CONNECTION_TIMEOUT_MS)
    }

    private fun cancelConnectionTimeout() {
        handler.removeCallbacks(connectionTimeoutRunnable)
    }

    // ── Bluetooth adapter state receiver ────────────────────────────────────
    // Detects user turning Bluetooth off mid-scan / mid-pairing

    private fun registerBluetoothStateReceiver() {
        safeUnregister(bluetoothStateReceiver)
        bluetoothStateReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
                val state = intent.getIntExtra(
                    BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR
                )
                if (state == BluetoothAdapter.STATE_OFF ||
                    state == BluetoothAdapter.STATE_TURNING_OFF
                ) {
                    Log.w(TAG, "Bluetooth turned off during connection")
                    handler.post { handleConnectionFailure("Bluetooth was turned off") }
                }
            }
        }
        ContextCompat.registerReceiver(
            context, bluetoothStateReceiver!!,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    // ── Bond state receiver ─────────────────────────────────────────────────
    // Detects pairing success, failure, or user cancellation

    private fun registerBondStateReceiver() {
        safeUnregister(bondStateReceiver)
        bondStateReceiver = object : BroadcastReceiver() {
            @Suppress("MissingPermission")
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED) return
                val device: BluetoothDevice? =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(
                            BluetoothDevice.EXTRA_DEVICE,
                            BluetoothDevice::class.java
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                if (device?.address != currentDevice?.macAddress) return

                val bondState = intent.getIntExtra(
                    BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE
                )
                val prevState = intent.getIntExtra(
                    BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.BOND_NONE
                )
                Log.d(TAG, "Bond state: $prevState → $bondState for ${device?.address}")

                handler.post {
                    when (bondState) {
                        BluetoothDevice.BOND_BONDING -> {
                            if (connectionState == ConnectionState.CONNECTING) {
                                updateState(ConnectionState.BONDING, null)
                            }
                            onBondStateChanged?.invoke(BleDeviceInfo.BondState.BONDING)
                        }
                        BluetoothDevice.BOND_BONDED -> {
                            onBondStateChanged?.invoke(BleDeviceInfo.BondState.BONDED)
                        }
                        BluetoothDevice.BOND_NONE -> {
                            onBondStateChanged?.invoke(BleDeviceInfo.BondState.NONE)
                            if (prevState == BluetoothDevice.BOND_BONDING) {
                                handleConnectionFailure(
                                    "Pairing failed or was cancelled by user"
                                )
                            }
                        }
                    }
                }
            }
        }
        ContextCompat.registerReceiver(
            context, bondStateReceiver!!,
            IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    private fun unregisterReceivers() {
        safeUnregister(bluetoothStateReceiver); bluetoothStateReceiver = null
        safeUnregister(bondStateReceiver);      bondStateReceiver = null
    }

    private fun safeUnregister(receiver: BroadcastReceiver?) {
        if (receiver == null) return
        try { context.unregisterReceiver(receiver) } catch (_: IllegalArgumentException) { }
    }

    // ── GATT callback ───────────────────────────────────────────────────────

    private val gattCallback = object : BluetoothGattCallback() {

        @Suppress("MissingPermission")
        override fun onConnectionStateChange(
            gatt: BluetoothGatt, status: Int, newState: Int
        ) {
            Log.d(TAG, "onConnectionStateChange: status=$status newState=$newState")
            when {
                // ── Successfully connected ──────────────────────────────────
                newState == BluetoothProfile.STATE_CONNECTED &&
                        status == BluetoothGatt.GATT_SUCCESS -> {
                    updateState(ConnectionState.DISCOVERING_SERVICES, null)
                    // Brief delay before service discovery improves reliability
                    handler.postDelayed({
                        if (connectionState != ConnectionState.DISCOVERING_SERVICES) return@postDelayed
                        if (!isBluetoothEnabled()) {
                            handleConnectionFailure(
                                "Bluetooth turned off before service discovery"
                            )
                            return@postDelayed
                        }
                        if (!hasConnectPermission()) {
                            handleConnectionFailure(
                                "Permission revoked before service discovery"
                            )
                            return@postDelayed
                        }
                        try { gatt.discoverServices() }
                        catch (e: SecurityException) {
                            handleConnectionFailure("Permission error: ${e.message}")
                        }
                    }, SERVICE_DISCOVERY_DELAY_MS)
                }

                // ── Disconnected ────────────────────────────────────────────
                newState == BluetoothProfile.STATE_DISCONNECTED -> {
                    when {
                        // GATT 133 during initial connect → retry
                        status == GATT_ERROR_133 &&
                                connectionState == ConnectionState.CONNECTING &&
                                retryCount < MAX_RETRIES -> {
                            Log.w(TAG, "GATT error 133 — scheduling retry")
                            handler.post { retryConnection() }
                        }
                        // Still setting up → treat as failure
                        connectionState in listOf(
                            ConnectionState.CONNECTING,
                            ConnectionState.DISCOVERING_SERVICES,
                            ConnectionState.BONDING
                        ) -> {
                            val msg = if (status == BluetoothGatt.GATT_SUCCESS)
                                "Device disconnected during setup"
                            else
                                "Connection failed (GATT status $status)"
                            handler.post { handleConnectionFailure(msg) }
                        }
                        // Was fully connected → unexpected disconnect
                        else -> {
                            Log.d(TAG, "Device disconnected (status $status)")
                            handler.post {
                                cancelConnectionTimeout()
                                unregisterReceivers()
                                safeCloseGatt()
                                connectionState = ConnectionState.DISCONNECTED
                                val reason =
                                    if (status != BluetoothGatt.GATT_SUCCESS)
                                        "Device disconnected unexpectedly (status $status)"
                                    else null
                                onConnectionStateChanged?.invoke(
                                    ConnectionState.DISCONNECTED, reason
                                )
                            }
                        }
                    }
                }
            }
        }

        @Suppress("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                cancelConnectionTimeout()
                val uuids = gatt.services.map { it.uuid.toString() }
                Log.d(TAG, "Discovered ${uuids.size} services")
                handler.post {
                    updateState(ConnectionState.CONNECTED, null)
                    onServiceDiscovered?.invoke(uuids)
                }
                enableAllNotifiableCharacteristics(gatt)
            } else {
                handler.post {
                    handleConnectionFailure("Service discovery failed (status $status)")
                }
            }
        }

        /* ── Characteristic callbacks: override both legacy and API-33+ ── */

        // API 33+ (TIRAMISU)
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                onCharacteristicRead?.invoke(characteristic.uuid.toString(), value)
            } else {
                Log.e(TAG, "Read failed ${characteristic.uuid}: status=$status")
            }
        }

        // Legacy (API < 33)
        @Deprecated("Deprecated in API 33")
        @Suppress("DEPRECATION")
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    onCharacteristicRead?.invoke(
                        characteristic.uuid.toString(),
                        characteristic.value ?: byteArrayOf()
                    )
                }
            }
        }

        // API 33+
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            onCharacteristicChanged?.invoke(characteristic.uuid.toString(), value)
        }

        // Legacy (API < 33)
        @Deprecated("Deprecated in API 33")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                onCharacteristicChanged?.invoke(
                    characteristic.uuid.toString(),
                    characteristic.value ?: byteArrayOf()
                )
            }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                Log.d(TAG, "Descriptor written: ${descriptor.uuid}")
            } else {
                Log.e(TAG, "Descriptor write failed: ${descriptor.uuid} status=$status")
            }
            isWritingDescriptor = false
            handler.post { processNextDescriptorWrite() }
        }
    }

    // ── Notification / Indication helpers ───────────────────────────────────

    @Suppress("MissingPermission")
    private fun setCharacteristicNotification(
        characteristic: BluetoothGattCharacteristic,
        descriptorValue: ByteArray
    ) {
        if (!hasConnectPermission()) {
            notifyError("Permission lost — cannot enable notifications"); return
        }
        try {
            gatt?.setCharacteristicNotification(characteristic, true)
            characteristic.getDescriptor(CCCD_UUID)?.let { descriptor ->
                queueDescriptorWrite(descriptor, descriptorValue)
            }
        } catch (e: SecurityException) {
            notifyError("Permission error enabling notifications: ${e.message}")
        }
    }

    private fun queueDescriptorWrite(
        descriptor: BluetoothGattDescriptor, value: ByteArray
    ) {
        pendingDescriptorWrites.add(descriptor to value)
        if (!isWritingDescriptor) processNextDescriptorWrite()
    }

    @Suppress("MissingPermission")
    private fun processNextDescriptorWrite() {
        if (pendingDescriptorWrites.isEmpty() || !hasConnectPermission()) return
        val (descriptor, value) = pendingDescriptorWrites.removeAt(0)
        isWritingDescriptor = true
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt?.writeDescriptor(descriptor, value)
            } else {
                @Suppress("DEPRECATION")
                descriptor.value = value
                @Suppress("DEPRECATION")
                gatt?.writeDescriptor(descriptor)
            }
        } catch (e: SecurityException) {
            isWritingDescriptor = false
            notifyError("Permission error writing descriptor: ${e.message}")
        }
    }

    @Suppress("MissingPermission")
    private fun enableAllNotifiableCharacteristics(gatt: BluetoothGatt) {
        if (!hasConnectPermission()) return
        gatt.services.forEach { service ->
            service.characteristics.forEach { c ->
                val props = c.properties
                when {
                    (props and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0 ->
                        setCharacteristicNotification(c, byteArrayOf(0x01, 0x00))
                    (props and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0 ->
                        setCharacteristicNotification(c, byteArrayOf(0x02, 0x00))
                }
            }
        }
    }

    // ── Utility ─────────────────────────────────────────────────────────────

    private fun findCharacteristic(uuid: String): BluetoothGattCharacteristic? {
        gatt?.services?.forEach { service ->
            service.characteristics.forEach { c ->
                if (c.uuid.toString() == uuid) return c
            }
        }
        return null
    }

    /** Guards that we are CONNECTED, BT is on, and permission is held. */
    private fun guardConnected(operation: String): Boolean {
        if (connectionState != ConnectionState.CONNECTED) {
            Log.w(TAG, "$operation called but state=$connectionState"); return false
        }
        if (!hasConnectPermission()) { notifyError("Permission lost"); return false }
        if (!isBluetoothEnabled())   { notifyError("Bluetooth disabled"); return false }
        return true
    }

    private fun updateState(newState: ConnectionState, message: String?) {
        connectionState = newState
        onConnectionStateChanged?.invoke(newState, message)
    }

    private fun notifyError(message: String) {
        Log.e(TAG, message)
        onError?.invoke(message)
    }
}

package com.sleepalfa.sleepalfa.bluetooth

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

/**
 * BluetoothStateManager monitors the state of Bluetooth and Location services.
 * It provides real-time notifications when these services are enabled or disabled,
 * allowing the app to respond appropriately (e.g., showing a message to the user).
 *
 * Usage:
 * 1. Create an instance in your Activity/Fragment
 * 2. Register the manager in onCreate/onStart
 * 3. Unregister in onDestroy/onStop (or use lifecycle observer)
 * 4. Implement the StateChangeListener to handle state changes
 *
 * Example:
 * ```kotlin
 * val stateManager = BluetoothStateManager(context)
 * stateManager.setListener(object : BluetoothStateManager.StateChangeListener {
 *     override fun onBluetoothStateChanged(enabled: Boolean) {
 *         if (!enabled) showBluetoothDisabledMessage()
 *     }
 *     override fun onLocationStateChanged(enabled: Boolean) {
 *         if (!enabled) showLocationDisabledMessage()
 *     }
 *     override fun onStateChanged(state: SystemState) {
 *         updateUI(state)
 *     }
 * })
 * stateManager.register()
 * ```
 */
class BluetoothStateManager(private val context: Context) : DefaultLifecycleObserver {

    companion object {
        private const val TAG = "BluetoothStateManager"
    }

    /**
     * Listener interface for state changes
     */
    interface StateChangeListener {
        /**
         * Called when Bluetooth is turned on or off
         * @param enabled True if Bluetooth is now enabled
         */
        fun onBluetoothStateChanged(enabled: Boolean)

        /**
         * Called when Location services are turned on or off
         * @param enabled True if Location is now enabled
         */
        fun onLocationStateChanged(enabled: Boolean)

        /**
         * Called when any state changes, providing the complete current state
         * @param state The current system state
         */
        fun onStateChanged(state: SystemState)
    }

    /**
     * Represents the current state of Bluetooth and Location services
     */
    data class SystemState(
        /** Whether Bluetooth is enabled */
        val isBluetoothEnabled: Boolean,

        /** Whether Location services are enabled */
        val isLocationEnabled: Boolean,

        /** Whether the device has Bluetooth hardware */
        val hasBluetoothHardware: Boolean,

        /** Whether the device has BLE support */
        val hasBleSupport: Boolean,

        /** Current Bluetooth adapter state */
        val bluetoothAdapterState: BluetoothAdapterState,

        /** Error message if any critical issue */
        val errorMessage: String?
    ) {
        /**
         * Returns true if both Bluetooth and Location are ready for BLE scanning
         */
        fun isReadyForScanning(): Boolean {
            return isBluetoothEnabled && isLocationEnabled && hasBluetoothHardware && hasBleSupport
        }

        /**
         * Returns a human-readable message describing what's wrong, or null if everything is OK
         */
        fun getIssueMessage(): String? {
            return when {
                !hasBluetoothHardware -> "This device does not support Bluetooth"
                !hasBleSupport -> "This device does not support Bluetooth Low Energy"
                !isBluetoothEnabled && !isLocationEnabled -> "Please enable Bluetooth and Location"
                !isBluetoothEnabled -> "Please enable Bluetooth to scan for devices"
                !isLocationEnabled -> "Please enable Location to scan for devices"
                errorMessage != null -> errorMessage
                else -> null
            }
        }
    }

    /**
     * Enum representing the Bluetooth adapter state
     */
    enum class BluetoothAdapterState {
        OFF,
        TURNING_ON,
        ON,
        TURNING_OFF,
        UNKNOWN
    }

    private var listener: StateChangeListener? = null
    private var isRegistered = false

    private val bluetoothManager: BluetoothManager? by lazy {
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    }

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        bluetoothManager?.adapter
    }

    private val locationManager: LocationManager? by lazy {
        context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    }

    // BroadcastReceiver for Bluetooth state changes
    private val bluetoothStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                val state = intent.getIntExtra(
                    BluetoothAdapter.EXTRA_STATE,
                    BluetoothAdapter.ERROR
                )

                Log.d(TAG, "Bluetooth state changed: $state")

                // Only notify on definitive states, ignore transitional
                // (TURNING_ON / TURNING_OFF) to avoid false alerts
                when (state) {
                    BluetoothAdapter.STATE_ON -> {
                        listener?.onBluetoothStateChanged(true)
                        listener?.onStateChanged(getCurrentState())
                    }
                    BluetoothAdapter.STATE_OFF -> {
                        listener?.onBluetoothStateChanged(false)
                        listener?.onStateChanged(getCurrentState())
                    }
                    // TURNING_ON, TURNING_OFF — ignored
                }
            }
        }
    }

    // BroadcastReceiver for Location state changes
    private val locationStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == LocationManager.PROVIDERS_CHANGED_ACTION ||
                intent?.action == LocationManager.MODE_CHANGED_ACTION) {

                val enabled = isLocationEnabled()
                Log.d(TAG, "Location state changed: $enabled")

                listener?.onLocationStateChanged(enabled)
                listener?.onStateChanged(getCurrentState())
            }
        }
    }

    /**
     * Set the listener for state changes
     */
    fun setListener(listener: StateChangeListener?) {
        this.listener = listener
    }

    /**
     * Register the broadcast receivers to start monitoring state changes.
     * Call this in Activity.onCreate() or Fragment.onStart()
     */
    fun register() {
        if (isRegistered) {
            Log.w(TAG, "Already registered")
            return
        }

        // Register Bluetooth state receiver
        val bluetoothFilter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
        ContextCompat.registerReceiver(
            context,
            bluetoothStateReceiver,
            bluetoothFilter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        // Register Location state receiver
        val locationFilter = IntentFilter().apply {
            addAction(LocationManager.PROVIDERS_CHANGED_ACTION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                addAction(LocationManager.MODE_CHANGED_ACTION)
            }
        }
        ContextCompat.registerReceiver(
            context,
            locationStateReceiver,
            locationFilter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        isRegistered = true
        Log.d(TAG, "State receivers registered")

        // Notify listener of current state
        listener?.onStateChanged(getCurrentState())
    }

    /**
     * Unregister the broadcast receivers to stop monitoring state changes.
     * Call this in Activity.onDestroy() or Fragment.onStop()
     */
    fun unregister() {
        if (!isRegistered) {
            Log.w(TAG, "Not registered")
            return
        }

        try {
            context.unregisterReceiver(bluetoothStateReceiver)
            context.unregisterReceiver(locationStateReceiver)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Receiver was not registered: ${e.message}")
        }

        isRegistered = false
        Log.d(TAG, "State receivers unregistered")
    }

    /**
     * Lifecycle observer callbacks - automatically register/unregister
     */
    override fun onStart(owner: LifecycleOwner) {
        register()
    }

    override fun onStop(owner: LifecycleOwner) {
        unregister()
    }

    /**
     * Check if Bluetooth is currently enabled
     */
    fun isBluetoothEnabled(): Boolean {
        return bluetoothAdapter?.isEnabled == true
    }

    /**
     * Check if Location services are currently enabled
     */
    fun isLocationEnabled(): Boolean {
        val locationManager = this.locationManager ?: return false

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            LocationManagerCompat.isLocationEnabled(locationManager)
        } else {
            // For older versions, check if any provider is enabled
            @Suppress("DEPRECATION")
            locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
    }

    /**
     * Check if the device has Bluetooth hardware
     */
    fun hasBluetoothHardware(): Boolean {
        return context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_BLUETOOTH)
    }

    /**
     * Check if the device supports BLE
     */
    fun hasBleSupport(): Boolean {
        return context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_BLUETOOTH_LE)
    }

    /**
     * Get the current Bluetooth adapter state
     */
    fun getBluetoothAdapterState(): BluetoothAdapterState {
        val adapter = bluetoothAdapter ?: return BluetoothAdapterState.UNKNOWN

        return when (adapter.state) {
            BluetoothAdapter.STATE_OFF -> BluetoothAdapterState.OFF
            BluetoothAdapter.STATE_TURNING_ON -> BluetoothAdapterState.TURNING_ON
            BluetoothAdapter.STATE_ON -> BluetoothAdapterState.ON
            BluetoothAdapter.STATE_TURNING_OFF -> BluetoothAdapterState.TURNING_OFF
            else -> BluetoothAdapterState.UNKNOWN
        }
    }

    /**
     * Get the current system state
     */
    fun getCurrentState(): SystemState {
        return SystemState(
            isBluetoothEnabled = isBluetoothEnabled(),
            isLocationEnabled = isLocationEnabled(),
            hasBluetoothHardware = hasBluetoothHardware(),
            hasBleSupport = hasBleSupport(),
            bluetoothAdapterState = getBluetoothAdapterState(),
            errorMessage = null
        )
    }

    /**
     * Request user to enable Bluetooth by starting the system Bluetooth settings
     */
    fun requestEnableBluetooth(): Intent {
        return Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
    }

    /**
     * Open Bluetooth settings
     */
    fun openBluetoothSettings(): Intent {
        return Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
    }

    /**
     * Open Location settings
     */
    fun openLocationSettings(): Intent {
        return Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
    }

    /**
     * Open app settings (for permissions)
     */
    fun openAppSettings(): Intent {
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = android.net.Uri.fromParts("package", context.packageName, null)
        }
    }
}

/**
 * Simple listener adapter with default empty implementations.
 * Extend this if you only need to handle specific events.
 */
abstract class SimpleStateChangeListener : BluetoothStateManager.StateChangeListener {
    override fun onBluetoothStateChanged(enabled: Boolean) {}
    override fun onLocationStateChanged(enabled: Boolean) {}
    override fun onStateChanged(state: BluetoothStateManager.SystemState) {}
}

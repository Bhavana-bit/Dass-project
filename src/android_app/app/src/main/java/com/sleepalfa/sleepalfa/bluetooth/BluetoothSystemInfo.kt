package com.sleepalfa.sleepalfa.bluetooth

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.location.LocationManager
import android.os.Build
import androidx.core.location.LocationManagerCompat
import com.sleepalfa.sleepalfa.permissions.PermissionUtils

/**
 * BluetoothSystemInfo provides a snapshot of the current Bluetooth and
 * Location system state, including permissions status.
 *
 * Use this class to quickly check the system readiness for BLE operations.
 */
data class BluetoothSystemInfo(
    /** Whether Bluetooth hardware is available */
    val hasBluetoothHardware: Boolean,

    /** Whether BLE is supported */
    val hasBleSupport: Boolean,

    /** Whether Bluetooth is currently enabled */
    val isBluetoothEnabled: Boolean,

    /** Whether Location services are enabled */
    val isLocationEnabled: Boolean,

    /** Whether all required permissions are granted */
    val hasAllPermissions: Boolean,

    /** Whether scan permission is granted */
    val hasScanPermission: Boolean,

    /** Whether connect permission is granted */
    val hasConnectPermission: Boolean,

    /** Whether location permission is granted */
    val hasLocationPermission: Boolean,

    /** List of missing permissions */
    val missingPermissions: List<String>,

    /** Android API level */
    val androidApiLevel: Int,

    /** Android version string */
    val androidVersion: String
) {
    /**
     * Returns true if the system is ready for BLE scanning
     */
    fun isReadyForScanning(): Boolean {
        return hasBluetoothHardware &&
                hasBleSupport &&
                isBluetoothEnabled &&
                isLocationEnabled &&
                hasScanPermission &&
                hasLocationPermission
    }

    /**
     * Returns true if the system is ready for BLE connection
     */
    fun isReadyForConnection(): Boolean {
        return hasBluetoothHardware &&
                hasBleSupport &&
                isBluetoothEnabled &&
                hasConnectPermission
    }

    /**
     * Get a list of issues preventing BLE functionality
     */
    fun getIssues(): List<String> {
        val issues = mutableListOf<String>()

        if (!hasBluetoothHardware) {
            issues.add("Device does not have Bluetooth hardware")
        }
        if (!hasBleSupport) {
            issues.add("Device does not support Bluetooth Low Energy")
        }
        if (!isBluetoothEnabled) {
            issues.add("Bluetooth is disabled")
        }
        if (!isLocationEnabled) {
            issues.add("Location services are disabled")
        }
        if (!hasScanPermission) {
            issues.add("Bluetooth scan permission not granted")
        }
        if (!hasConnectPermission) {
            issues.add("Bluetooth connect permission not granted")
        }
        if (!hasLocationPermission) {
            issues.add("Location permission not granted")
        }

        return issues
    }

    /**
     * Get a user-friendly status message
     */
    fun getStatusMessage(): String {
        return when {
            isReadyForScanning() -> "Ready to scan for devices"
            !hasBluetoothHardware -> "This device doesn't support Bluetooth"
            !hasBleSupport -> "This device doesn't support Bluetooth Low Energy"
            !isBluetoothEnabled -> "Please enable Bluetooth"
            !isLocationEnabled -> "Please enable Location services"
            !hasAllPermissions -> "Please grant required permissions"
            else -> "Unknown issue"
        }
    }

    companion object {
        /**
         * Create a BluetoothSystemInfo from the current system state
         */
        fun fromContext(context: Context): BluetoothSystemInfo {
            val hasBluetoothHardware = context.packageManager
                .hasSystemFeature(android.content.pm.PackageManager.FEATURE_BLUETOOTH)
            val hasBleSupport = context.packageManager
                .hasSystemFeature(android.content.pm.PackageManager.FEATURE_BLUETOOTH_LE)

            val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val bluetoothAdapter = bluetoothManager?.adapter
            val isBluetoothEnabled = bluetoothAdapter?.isEnabled == true

            val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            val isLocationEnabled = locationManager?.let {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    LocationManagerCompat.isLocationEnabled(it)
                } else {
                    @Suppress("DEPRECATION")
                    it.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                            it.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
                }
            } ?: false

            val hasScanPermission = PermissionUtils.hasScanPermission(context)
            val hasConnectPermission = PermissionUtils.hasConnectPermission(context)
            val hasLocationPermission = PermissionUtils.hasLocationPermission(context)
            val hasAllPermissions = PermissionUtils.hasBluetoothPermissions(context)
            val missingPermissions = PermissionUtils.getMissingPermissions(context)

            return BluetoothSystemInfo(
                hasBluetoothHardware = hasBluetoothHardware,
                hasBleSupport = hasBleSupport,
                isBluetoothEnabled = isBluetoothEnabled,
                isLocationEnabled = isLocationEnabled,
                hasAllPermissions = hasAllPermissions,
                hasScanPermission = hasScanPermission,
                hasConnectPermission = hasConnectPermission,
                hasLocationPermission = hasLocationPermission,
                missingPermissions = missingPermissions,
                androidApiLevel = Build.VERSION.SDK_INT,
                androidVersion = PermissionUtils.getAndroidVersionInfo()
            )
        }
    }
}

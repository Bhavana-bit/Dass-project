package com.sleepalfa.sleepalfa.permissions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * PermissionUtils provides static utility methods for checking permissions
 * across different Android versions (11-16).
 *
 * Android Permission Requirements:
 *
 * Android 11 (API 30):
 *   - ACCESS_FINE_LOCATION is REQUIRED for BLE scanning
 *   - BLUETOOTH, BLUETOOTH_ADMIN are auto-granted at install time
 *
 * Android 12+ (API 31+):
 *   - BLUETOOTH_SCAN is REQUIRED for BLE scanning
 *   - BLUETOOTH_CONNECT is REQUIRED for connecting to devices
 *   - ACCESS_FINE_LOCATION is OPTIONAL (but recommended for wearable accuracy)
 *
 * Use this class for quick permission checks when you don't need the full
 * PermissionManager functionality (e.g., in services or utility classes).
 */
object PermissionUtils {

    /**
     * Check if all required Bluetooth permissions are granted
     */
    fun hasBluetoothPermissions(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Android 12+
            checkPermission(context, Manifest.permission.BLUETOOTH_SCAN) &&
            checkPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            // Android 11
            checkPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    /**
     * Check if scanning permission is granted.
     * This is the essential permission needed for BLE scanning.
     */
    fun hasScanPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            checkPermission(context, Manifest.permission.BLUETOOTH_SCAN)
        } else {
            // Android 11 requires location for BLE scanning
            checkPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    /**
     * Check if connect permission is granted
     */
    fun hasConnectPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            checkPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            true // Auto-granted on Android 11
        }
    }

    /**
     * Check if location permission is granted.
     * On Android 11, this is required for BLE scanning.
     * On Android 12+, this is optional but recommended for wearable tracking.
     */
    fun hasLocationPermission(context: Context): Boolean {
        return checkPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
    }

    /**
     * Check if all permissions for full BLE functionality are granted.
     * This includes both essential and recommended permissions.
     */
    fun hasAllBlePermissions(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Android 12+: Core BT permissions + location for better accuracy
            checkPermission(context, Manifest.permission.BLUETOOTH_SCAN) &&
            checkPermission(context, Manifest.permission.BLUETOOTH_CONNECT) &&
            checkPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        } else {
            // Android 11: Only location is needed at runtime
            checkPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    /**
     * Check if a specific permission is granted
     */
    fun checkPermission(context: Context, permission: String): Boolean {
        return ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED
    }

    /**
     * Get the list of missing permissions for BLE functionality
     */
    fun getMissingPermissions(context: Context): List<String> {
        val required = getRequiredPermissions()
        return required.filter { !checkPermission(context, it) }
    }

    /**
     * Get the list of required permissions for BLE functionality based on Android version
     */
    fun getRequiredPermissions(): List<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        } else {
            listOf(
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        }
    }

    /**
     * Get the essential permissions for BLE scanning (minimum required).
     * Without these, BLE scanning will not work at all.
     */
    fun getEssentialPermissions(): List<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_SCAN)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    /**
     * Get Android version info for debugging
     */
    fun getAndroidVersionInfo(): String {
        return "Android API ${Build.VERSION.SDK_INT} (${Build.VERSION.RELEASE})"
    }

    /**
     * Check if running on Android 12 or higher (new Bluetooth permissions model)
     */
    fun isAndroid12OrHigher(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    }

    /**
     * Check if running on Android 13 or higher
     */
    fun isAndroid13OrHigher(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    }

    /**
     * Check if running on Android 14 or higher
     */
    fun isAndroid14OrHigher(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
    }

    /**
     * Check if running on Android 15 or higher
     */
    fun isAndroid15OrHigher(): Boolean {
        return Build.VERSION.SDK_INT >= 35 // API 35 = Android 15
    }

    /**
     * Check if running on Android 16 or higher
     */
    fun isAndroid16OrHigher(): Boolean {
        return Build.VERSION.SDK_INT >= 36 // API 36 = Android 16
    }
}

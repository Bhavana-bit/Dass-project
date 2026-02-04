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
     * Check if scanning permission is granted
     */
    fun hasScanPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            checkPermission(context, Manifest.permission.BLUETOOTH_SCAN)
        } else {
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
     * Check if location permission is granted
     */
    fun hasLocationPermission(context: Context): Boolean {
        return checkPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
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
}

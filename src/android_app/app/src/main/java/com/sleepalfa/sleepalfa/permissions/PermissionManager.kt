package com.sleepalfa.sleepalfa.permissions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

/**
 * PermissionManager handles all Bluetooth and Location permission requests
 * across different Android versions (11/API 30 through 16/API 36+).
 *
 * Android Permission Requirements by Version:
 *
 * Android 11 (API 30):
 *   - ACCESS_FINE_LOCATION (REQUIRED for BLE scanning)
 *   - BLUETOOTH (legacy, auto-granted at install time)
 *   - BLUETOOTH_ADMIN (legacy, auto-granted at install time)
 *
 * Android 12 (API 31) - Android 16+ (API 36+):
 *   - BLUETOOTH_SCAN (REQUIRED for scanning)
 *   - BLUETOOTH_CONNECT (REQUIRED for connecting)
 *   - ACCESS_FINE_LOCATION (OPTIONAL - only if you need to derive physical location from BLE)
 *
 *   Note: On Android 12+, if you don't need physical location, you can add
 *   android:usesPermissionFlags="neverForLocation" to BLUETOOTH_SCAN in manifest.
 *   We request it anyway for better wearable tracking accuracy.
 */
class PermissionManager(private val activity: ComponentActivity) {

    companion object {
        private const val TAG = "PermissionManager"

        // Request codes for legacy permission requests
        const val REQUEST_CODE_BLUETOOTH_PERMISSIONS = 1001
        const val REQUEST_CODE_LOCATION_PERMISSION = 1002
        const val REQUEST_CODE_ALL_PERMISSIONS = 1003
    }

    /**
     * Callback interface for permission results
     */
    interface PermissionCallback {
        /**
         * Called when all required permissions are granted
         */
        fun onAllPermissionsGranted()

        /**
         * Called when some permissions are denied
         * @param deniedPermissions List of denied permission names
         * @param permanentlyDenied True if user selected "Don't ask again"
         */
        fun onPermissionsDenied(deniedPermissions: List<String>, permanentlyDenied: Boolean)

        /**
         * Called to explain why permission is needed (before request)
         * @param permissions Permissions that need explanation
         * @param onProceed Call this to proceed with the permission request
         */
        fun onShouldShowRationale(permissions: List<String>, onProceed: () -> Unit)
    }

    private var permissionCallback: PermissionCallback? = null
    private var permissionLauncher: ActivityResultLauncher<Array<String>>? = null

    /**
     * Initialize the permission launcher. Call this in onCreate() of your Activity.
     */
    fun initialize() {
        permissionLauncher = activity.registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { permissions ->
            handlePermissionResults(permissions)
        }
    }

    /**
     * Returns all permissions required for BLE functionality based on the Android version.
     * This includes both essential and recommended permissions.
     */
    fun getRequiredPermissions(): List<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Android 12 (API 31) and above
            listOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.ACCESS_FINE_LOCATION // Recommended for wearable accuracy
            )
        } else {
            // Android 11 (API 30)
            listOf(
                Manifest.permission.ACCESS_FINE_LOCATION // Required for BLE scanning
            )
        }
    }

    /**
     * Returns only the essential permissions for BLE scanning.
     * Without these, scanning will not work at all.
     */
    fun getEssentialScanPermissions(): List<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Android 12+: BLUETOOTH_SCAN is the essential permission
            listOf(Manifest.permission.BLUETOOTH_SCAN)
        } else {
            // Android 11: ACCESS_FINE_LOCATION is required for BLE scanning
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    /**
     * Returns only the runtime permissions that need to be requested
     * (excludes permissions auto-granted at install time).
     */
    fun getRuntimePermissions(): List<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Android 12+: New Bluetooth permissions need runtime request
            // ACCESS_FINE_LOCATION is optional but recommended for wearables
            listOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        } else {
            // Android 11: Only location needs runtime request, Bluetooth perms are install-time
            listOf(
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        }
    }

    /**
     * Checks if all required permissions are granted.
     */
    fun hasAllPermissions(): Boolean {
        return getRuntimePermissions().all { permission ->
            ContextCompat.checkSelfPermission(activity, permission) == PackageManager.PERMISSION_GRANTED
        }
    }

    /**
     * Checks if the essential permissions for BLE scanning are granted.
     * This is a minimal check - scanning will work but some features may be limited.
     */
    fun hasEssentialScanPermissions(): Boolean {
        return getEssentialScanPermissions().all { permission ->
            ContextCompat.checkSelfPermission(activity, permission) == PackageManager.PERMISSION_GRANTED
        }
    }

    /**
     * Checks if Bluetooth scanning permission is granted.
     */
    fun hasBluetoothScanPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                activity,
                Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            // On Android 11, we need location permission for BLE scanning
            ContextCompat.checkSelfPermission(
                activity,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    /**
     * Checks if Bluetooth connect permission is granted.
     */
    fun hasBluetoothConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                activity,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            // On Android 11, BLUETOOTH permission is auto-granted at install time
            true
        }
    }

    /**
     * Checks if location permission is granted.
     */
    fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            activity,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Returns a map of all permissions and their current grant status.
     */
    fun getPermissionStatus(): Map<String, PermissionStatus> {
        val permissions = getRuntimePermissions()
        return permissions.associateWith { permission ->
            when {
                ContextCompat.checkSelfPermission(activity, permission) ==
                    PackageManager.PERMISSION_GRANTED -> PermissionStatus.GRANTED
                ActivityCompat.shouldShowRequestPermissionRationale(activity, permission) ->
                    PermissionStatus.DENIED_CAN_ASK
                else -> PermissionStatus.DENIED_PERMANENTLY
            }
        }
    }

    /**
     * Request all required permissions for BLE functionality.
     * Uses the ActivityResult API for modern permission handling.
     *
     * @param callback Callback to receive permission results
     */
    fun requestAllPermissions(callback: PermissionCallback) {
        this.permissionCallback = callback

        if (hasAllPermissions()) {
            callback.onAllPermissionsGranted()
            return
        }

        val permissionsToRequest = getRuntimePermissions().filter { permission ->
            ContextCompat.checkSelfPermission(activity, permission) != PackageManager.PERMISSION_GRANTED
        }

        if (permissionsToRequest.isEmpty()) {
            callback.onAllPermissionsGranted()
            return
        }

        // Check if we should show rationale for any permission
        val permissionsNeedingRationale = permissionsToRequest.filter { permission ->
            ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
        }

        if (permissionsNeedingRationale.isNotEmpty()) {
            callback.onShouldShowRationale(permissionsNeedingRationale) {
                launchPermissionRequest(permissionsToRequest)
            }
        } else {
            launchPermissionRequest(permissionsToRequest)
        }
    }

    /**
     * Request permissions using legacy ActivityCompat approach.
     * Use this if you cannot use the ActivityResult API.
     */
    fun requestAllPermissionsLegacy(requestCode: Int = REQUEST_CODE_ALL_PERMISSIONS) {
        val permissionsToRequest = getRuntimePermissions().filter { permission ->
            ContextCompat.checkSelfPermission(activity, permission) != PackageManager.PERMISSION_GRANTED
        }

        if (permissionsToRequest.isNotEmpty()) {
            ActivityCompat.requestPermissions(
                activity,
                permissionsToRequest.toTypedArray(),
                requestCode
            )
        }
    }

    /**
     * Handle permission results from legacy onRequestPermissionsResult.
     * Call this from your Activity's onRequestPermissionsResult.
     */
    fun handleLegacyPermissionResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
        callback: PermissionCallback
    ): Boolean {
        if (requestCode != REQUEST_CODE_ALL_PERMISSIONS &&
            requestCode != REQUEST_CODE_BLUETOOTH_PERMISSIONS &&
            requestCode != REQUEST_CODE_LOCATION_PERMISSION) {
            return false
        }

        val deniedPermissions = permissions.filterIndexed { index, _ ->
            grantResults.getOrElse(index) { PackageManager.PERMISSION_DENIED } !=
                PackageManager.PERMISSION_GRANTED
        }

        if (deniedPermissions.isEmpty()) {
            callback.onAllPermissionsGranted()
        } else {
            val permanentlyDenied = deniedPermissions.any { permission ->
                !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
            }
            callback.onPermissionsDenied(deniedPermissions, permanentlyDenied)
        }

        return true
    }

    private fun launchPermissionRequest(permissions: List<String>) {
        Log.d(TAG, "Requesting permissions: $permissions")

        permissionLauncher?.launch(permissions.toTypedArray())
            ?: run {
                Log.e(TAG, "Permission launcher not initialized. Call initialize() first.")
                // Fall back to legacy method
                requestAllPermissionsLegacy()
            }
    }

    private fun handlePermissionResults(permissions: Map<String, Boolean>) {
        Log.d(TAG, "Permission results: $permissions")

        val deniedPermissions = permissions.filter { !it.value }.keys.toList()

        if (deniedPermissions.isEmpty()) {
            permissionCallback?.onAllPermissionsGranted()
        } else {
            // Check if any permission is permanently denied
            val permanentlyDenied = deniedPermissions.any { permission ->
                !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
            }
            permissionCallback?.onPermissionsDenied(deniedPermissions, permanentlyDenied)
        }
    }

    /**
     * Gets a human-readable name for a permission.
     */
    fun getPermissionDisplayName(permission: String): String {
        return when (permission) {
            Manifest.permission.BLUETOOTH_SCAN -> "Bluetooth Scan"
            Manifest.permission.BLUETOOTH_CONNECT -> "Bluetooth Connect"
            Manifest.permission.ACCESS_FINE_LOCATION -> "Location"
            Manifest.permission.ACCESS_COARSE_LOCATION -> "Approximate Location"
            Manifest.permission.BLUETOOTH -> "Bluetooth"
            Manifest.permission.BLUETOOTH_ADMIN -> "Bluetooth Admin"
            else -> permission.substringAfterLast(".")
        }
    }

    /**
     * Gets an explanation for why a permission is needed.
     */
    fun getPermissionRationale(permission: String): String {
        return when (permission) {
            Manifest.permission.BLUETOOTH_SCAN ->
                "Bluetooth scanning is required to find nearby wearable devices like fitness trackers and smartwatches."
            Manifest.permission.BLUETOOTH_CONNECT ->
                "Bluetooth connection permission is required to connect to your wearable device and sync sleep data."
            Manifest.permission.ACCESS_FINE_LOCATION ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    "Location permission helps improve the accuracy of Bluetooth scanning and device detection."
                } else {
                    "Location permission is required on this Android version to scan for Bluetooth devices."
                }
            else -> "This permission is required for the app to function properly."
        }
    }

    /**
     * Gets the current Android SDK version.
     */
    fun getAndroidVersion(): Int = Build.VERSION.SDK_INT

    /**
     * Gets a human-readable Android version name.
     */
    fun getAndroidVersionName(): String {
        return when (Build.VERSION.SDK_INT) {
            Build.VERSION_CODES.R -> "Android 11"
            Build.VERSION_CODES.S -> "Android 12"
            Build.VERSION_CODES.S_V2 -> "Android 12L"
            Build.VERSION_CODES.TIRAMISU -> "Android 13"
            Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> "Android 14"
            35 -> "Android 15" // API 35
            36 -> "Android 16" // API 36
            else -> "Android API ${Build.VERSION.SDK_INT}"
        }
    }

    /**
     * Enum representing permission status
     */
    enum class PermissionStatus {
        /** Permission is granted */
        GRANTED,
        /** Permission was denied but can still be requested */
        DENIED_CAN_ASK,
        /** Permission was denied with "Don't ask again" or is restricted */
        DENIED_PERMANENTLY
    }
}

/**
 * Extension function to easily check BLE permissions from any Context.
 */
fun Context.hasBlePermissions(): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) ==
            PackageManager.PERMISSION_GRANTED &&
        ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
    } else {
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    }
}

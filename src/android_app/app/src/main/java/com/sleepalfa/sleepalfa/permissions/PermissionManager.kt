package com.sleepalfa.sleepalfa.permissions

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

/**
 * Orchestrates runtime Bluetooth / Location permission requests on API 30+.
 *
 * Checks grants, shows rationale when Android asks, launches the request,
 * and dispatches the result through [PermissionCallback]. The actual
 * SDK-gated permission list lives in [PermissionCatalog].
 */
class PermissionManager(private val activity: ComponentActivity) {

    companion object {
        private const val TAG = "PermissionManager"
    }

    interface PermissionCallback {
        /** All requested permissions were granted. */
        fun onAllPermissionsGranted()

        /**
         * At least one permission was denied. [permanentlyDenied] is true when
         * the user picked "Don't ask again" for any of them.
         */
        fun onPermissionsDenied(deniedPermissions: List<String>, permanentlyDenied: Boolean)

        /**
         * Android wants us to explain before (re-)requesting. Call [onProceed]
         * once the rationale UI is dismissed.
         */
        fun onShouldShowRationale(permissions: List<String>, onProceed: () -> Unit)
    }

    private var callback: PermissionCallback? = null
    private var launcher: ActivityResultLauncher<Array<String>>? = null

    /** Register the launcher. Call from `Activity.onCreate()`. */
    fun initialize() {
        launcher = activity.registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { results -> dispatchResults(results) }
    }

    // ── Grant checks ────────────────────────────────────────────

    /** True when every permission in [PermissionCatalog.runtime] is granted. */
    fun hasAllPermissions(): Boolean =
        PermissionCatalog.runtime().all(::isGranted)

    /** True when BLUETOOTH_CONNECT is granted (auto-granted on pre-API-31). */
    fun hasBluetoothConnectPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            isGranted(Manifest.permission.BLUETOOTH_CONNECT)
        else
            true

    // ── Request flow ────────────────────────────────────────────────

    /** Request every missing runtime permission and dispatch via [callback]. */
    fun requestAllPermissions(callback: PermissionCallback) {
        this.callback = callback

        val missing = PermissionCatalog.runtime().filter { !isGranted(it) }
        if (missing.isEmpty()) {
            callback.onAllPermissionsGranted()
            return
        }

        val needsRationale = missing.filter(::shouldShowRationale)
        if (needsRationale.isNotEmpty()) {
            callback.onShouldShowRationale(needsRationale) { launchRequest(missing) }
        } else {
            launchRequest(missing)
        }
    }

    // ── Presentation helpers ────────────────────────────────────

    /** User-facing name for a permission constant. */
    fun getPermissionDisplayName(permission: String): String = when (permission) {
        Manifest.permission.BLUETOOTH_SCAN       -> "Bluetooth Scan"
        Manifest.permission.BLUETOOTH_CONNECT    -> "Bluetooth Connect"
        Manifest.permission.ACCESS_FINE_LOCATION -> "Location"
        Manifest.permission.ACCESS_COARSE_LOCATION -> "Approximate Location"
        Manifest.permission.BLUETOOTH            -> "Bluetooth"
        Manifest.permission.BLUETOOTH_ADMIN      -> "Bluetooth Admin"
        else -> permission.substringAfterLast(".")
    }

    // ── Internals ───────────────────────────────────────────────

    private fun isGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(activity, permission) ==
            PackageManager.PERMISSION_GRANTED

    private fun shouldShowRationale(permission: String): Boolean =
        ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)

    private fun launchRequest(permissions: List<String>) {
        Log.d(TAG, "Requesting permissions: $permissions")
        val l = launcher
        if (l == null) {
            Log.e(TAG, "Permission launcher not initialised — did you call initialize()?")
            return
        }
        l.launch(permissions.toTypedArray())
    }

    private fun dispatchResults(results: Map<String, Boolean>) {
        Log.d(TAG, "Permission results: $results")
        val denied = results.filterValues { !it }.keys.toList()
        val cb = callback ?: return

        if (denied.isEmpty()) {
            cb.onAllPermissionsGranted()
            return
        }
        val permanentlyDenied = denied.any { !shouldShowRationale(it) }
        cb.onPermissionsDenied(denied, permanentlyDenied)
    }
}

/**
 * SDK-gated catalogue of Bluetooth / Location permissions. Decoupled from
 * [PermissionManager] so callers can inspect the list without an Activity.
 */
internal object PermissionCatalog {

    /**
     * Runtime permissions required at each SDK level.
     *
     * API 31+ needs the new Bluetooth runtime permissions plus fine location.
     * API 30 only needs fine location; legacy BLUETOOTH / BLUETOOTH_ADMIN are
     * install-time.
     */
    fun runtime(): List<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            listOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        else
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
}

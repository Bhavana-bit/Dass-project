package com.sleepalfa.sleepalfa

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.firebase.auth.ktx.auth
import com.google.firebase.ktx.Firebase
import com.sleepalfa.sleepalfa.AppPreferences
import com.sleepalfa.sleepalfa.bluetooth.BleDeviceInfo
import com.sleepalfa.sleepalfa.bluetooth.BleGattManager
import com.sleepalfa.sleepalfa.bluetooth.DeviceFilterManager
import com.sleepalfa.sleepalfa.permissions.PermissionManager

/**
 * BLE scanning UI — migrated from the old HomeActivity.
 * Navigated to from DevicesFragment when the user taps "Add Device".
 */
class ScannerFragment : Fragment() {

    private val bluetoothViewModel: BluetoothViewModel by activityViewModels()

    // ── Views ────────────────────────────────────────────────────────────
    private lateinit var statusText: TextView
    private lateinit var txtDeviceCount: TextView
    private lateinit var scanButton: Button
    private lateinit var scanProgress: ProgressBar
    private lateinit var deviceAdapter: DeviceAdapter
    private lateinit var chipBleOnly: Chip
    private lateinit var chipHideUnnamed: Chip
    private lateinit var txtSortSelector: TextView

    private val permissionManager: PermissionManager
        get() = (requireActivity() as MainActivity).permissionManager

    // ── Activity-result launcher for enabling Bluetooth ──────────────────
    private val enableBluetoothLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (bluetoothViewModel.bluetoothAdapter?.isEnabled == true) {
            startBleScan()
        } else {
            Toast.makeText(
                requireContext(), getString(R.string.bluetooth_required_for_scan), Toast.LENGTH_SHORT
            ).show()
        }
    }

    // ── Lifecycle ────────────────────────────────────────────────────────

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.fragment_scanner, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Bind views
        statusText     = view.findViewById(R.id.txtStatus)
        txtDeviceCount = view.findViewById(R.id.txtDeviceCount)
        scanButton     = view.findViewById(R.id.btnScan)
        scanProgress   = view.findViewById(R.id.scanProgress)
        chipBleOnly    = view.findViewById(R.id.chipBleOnly)
        chipHideUnnamed = view.findViewById(R.id.chipHideUnnamed)
        txtSortSelector = view.findViewById(R.id.txtSortSelector)

        setupFilterChips()
        setupRecyclerView()

        scanButton.setOnClickListener { startBleScan() }

        // ── Observe ViewModel state ──────────────────────────────────────
        bluetoothViewModel.scannedDevices.observe(viewLifecycleOwner) { devices ->
            deviceAdapter.updateDevices(devices)
            updateDeviceCountText()
        }

        bluetoothViewModel.isScanning.observe(viewLifecycleOwner) { scanning ->
            if (scanning) {
                scanButton.text = getString(R.string.scanning)
                scanButton.isEnabled = false
                scanProgress.visibility = View.VISIBLE
                statusText.text = getString(R.string.scanning_for_devices)
            } else {
                scanButton.text = getString(R.string.scan_bluetooth_devices)
                scanButton.isEnabled = true
                scanProgress.visibility = View.GONE
            }
        }

        bluetoothViewModel.connectionState.observe(viewLifecycleOwner) { state ->
            when (state) {
                BleGattManager.ConnectionState.CONNECTED -> {
                    Toast.makeText(requireContext(), getString(R.string.connected_excl), Toast.LENGTH_SHORT).show()
                    // Mark device setup as complete (first-run flow)
                    AppPreferences.setDeviceSetupComplete(requireContext(), true)
                    val uid = Firebase.auth.currentUser?.uid ?: ""
                    AppPreferences.setInitialSetupDone(requireContext(), uid, true)
                    // Navigate back to the devices screen
                    findNavController().popBackStack()
                }
                BleGattManager.ConnectionState.CONNECTING,
                BleGattManager.ConnectionState.BONDING,
                BleGattManager.ConnectionState.DISCOVERING_SERVICES -> {
                    scanButton.isEnabled = false
                    scanProgress.visibility = View.VISIBLE
                }
                BleGattManager.ConnectionState.DISCONNECTED -> {
                    scanButton.isEnabled = !bluetoothViewModel.isCurrentlyScanning()
                }
                else -> { /* DISCONNECTING — transitional */ }
            }
        }

        bluetoothViewModel.statusMessage.observe(viewLifecycleOwner) { msg ->
            statusText.text = msg
        }

        // If BT is off, prompt immediately
        if (bluetoothViewModel.bluetoothAdapter?.isEnabled != true) {
            promptEnableBluetooth()
        } else {
            // Auto-start scan when navigating to this screen
            startBleScan()
        }
    }

    // Note: onDestroyView() is intentionally not overridden —
    // the ViewModel owns the scan lifecycle.

    // ── RecyclerView ────────────────────────────────────────────────────

    private fun setupRecyclerView() {
        val rv = requireView().findViewById<RecyclerView>(R.id.rvDevices)
        deviceAdapter = DeviceAdapter { device -> onDeviceSelected(device) }
        deviceAdapter.setFilterManager(bluetoothViewModel.filterManager)
        rv.layoutManager = LinearLayoutManager(requireContext())
        rv.adapter = deviceAdapter
    }

    // ── Filter / sort chip wiring ───────────────────────────────────────

    private fun setupFilterChips() {
        val fm = bluetoothViewModel.filterManager

        chipBleOnly.setOnCheckedChangeListener { _, isChecked ->
            fm.bleOnly = isChecked
            applyFilters()
        }
        chipHideUnnamed.setOnCheckedChangeListener { _, isChecked ->
            fm.hideUnnamed = isChecked
            applyFilters()
        }
        txtSortSelector.setOnClickListener { showSortMenu() }
        updateSortLabel()
    }

    private fun showSortMenu() {
        val popup = PopupMenu(requireContext(), txtSortSelector)
        popup.menuInflater.inflate(R.menu.menu_sort, popup.menu)
        popup.setOnMenuItemClickListener { item ->
            val mode = when (item.itemId) {
                R.id.sort_name -> DeviceFilterManager.SortMode.NAME
                else           -> DeviceFilterManager.SortMode.SIGNAL
            }
            bluetoothViewModel.filterManager.sortMode = mode
            updateSortLabel()
            applyFilters()
            true
        }
        popup.show()
    }

    private fun updateSortLabel() {
        txtSortSelector.text = when (bluetoothViewModel.filterManager.sortMode) {
            DeviceFilterManager.SortMode.DEFAULT -> getString(R.string.sort_default)
            DeviceFilterManager.SortMode.SIGNAL  -> getString(R.string.sort_signal)
            DeviceFilterManager.SortMode.NAME    -> getString(R.string.sort_name)
        }
    }

    private fun applyFilters() {
        deviceAdapter.refilter()
        updateDeviceCountText()
    }

    private fun updateDeviceCountText() {
        val total = deviceAdapter.getRawDeviceCount()
        val visible = deviceAdapter.getVisibleDeviceCount()
        if (total == 0) {
            txtDeviceCount.visibility = View.GONE
        } else {
            txtDeviceCount.visibility = View.VISIBLE
            txtDeviceCount.text = if (visible == total) getString(R.string.device_count_total, total)
            else getString(R.string.device_count_filtered, visible, total)
        }
    }

    // ── Device connection ───────────────────────────────────────────────

    private fun onDeviceSelected(device: BleDeviceInfo) {
        // Already connected?
        if (bluetoothViewModel.connectedDevice.value?.macAddress == device.macAddress &&
            bluetoothViewModel.gattManager?.isConnected() == true
        ) {
            Toast.makeText(
                requireContext(),
                getString(R.string.already_connected_to, device.getDisplayName()),
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        // BT still on?
        if (bluetoothViewModel.bluetoothAdapter?.isEnabled != true) {
            showBluetoothDisabledAlert(); return
        }

        // Permission check
        if (!permissionManager.hasBluetoothConnectPermission()) {
            permissionManager.requestAllPermissions(object : PermissionManager.PermissionCallback {
                override fun onAllPermissionsGranted() { onDeviceSelected(device) }
                override fun onPermissionsDenied(
                    deniedPermissions: List<String>, permanentlyDenied: Boolean
                ) {
                    if (permanentlyDenied) showPermissionPermanentlyDeniedDialog(deniedPermissions)
                    else Toast.makeText(
                        requireContext(),
                        getString(R.string.bluetooth_connect_permission_required), Toast.LENGTH_SHORT
                    ).show()
                }
                override fun onShouldShowRationale(
                    permissions: List<String>, onProceed: () -> Unit
                ) { showPermissionRationaleDialog(permissions, onProceed) }
            })
            return
        }

        // Initiate connection via ViewModel
        statusText.text = getString(R.string.connecting_to_device, device.getDisplayName())
        scanProgress.visibility = View.VISIBLE
        scanButton.isEnabled = false

        if (!bluetoothViewModel.connectDevice(device)) {
            statusText.text = getString(R.string.connection_failed)
            scanProgress.visibility = View.GONE
            scanButton.isEnabled = true
        }
    }

    // ── Scan with precondition checks ───────────────────────────────────

    private fun startBleScan() {
        val systemState = bluetoothViewModel.getCurrentSystemState() ?: return

        if (!systemState.hasBluetoothHardware || !systemState.hasBleSupport) {
            Toast.makeText(requireContext(), getString(R.string.no_ble_support), Toast.LENGTH_LONG).show()
            return
        }
        if (!systemState.isBluetoothEnabled) { promptEnableBluetooth(); return }
        if (!systemState.isLocationEnabled && Build.VERSION.SDK_INT <= Build.VERSION_CODES.R) {
            showLocationDisabledAlert(); return
        }

        if (!permissionManager.hasAllPermissions()) {
            permissionManager.requestAllPermissions(object : PermissionManager.PermissionCallback {
                override fun onAllPermissionsGranted() { startBleScan() }
                override fun onPermissionsDenied(
                    deniedPermissions: List<String>, permanentlyDenied: Boolean
                ) {
                    if (permanentlyDenied) showPermissionPermanentlyDeniedDialog(deniedPermissions)
                    else Toast.makeText(
                        requireContext(),
                        getString(R.string.permissions_required_scan), Toast.LENGTH_SHORT
                    ).show()
                }
                override fun onShouldShowRationale(
                    permissions: List<String>, onProceed: () -> Unit
                ) { showPermissionRationaleDialog(permissions, onProceed) }
            })
            return
        }

        bluetoothViewModel.startScan()
    }

    // ── Bluetooth enable prompt ─────────────────────────────────────────

    private fun promptEnableBluetooth() {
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

    // ── Alert dialogs ───────────────────────────────────────────────────

    private fun showBluetoothDisabledAlert() {
        AlertDialog.Builder(requireContext())
            .setTitle(getString(R.string.bluetooth_disabled_title))
            .setMessage(getString(R.string.bluetooth_disabled_message))
            .setPositiveButton(getString(R.string.enable_bluetooth)) { _, _ -> promptEnableBluetooth() }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showLocationDisabledAlert() {
        AlertDialog.Builder(requireContext())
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
        AlertDialog.Builder(requireContext())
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
        AlertDialog.Builder(requireContext())
            .setTitle(getString(R.string.permission_denied_title))
            .setMessage(getString(R.string.permission_denied_permanently_message, names))
            .setPositiveButton(getString(R.string.open_settings)) { _, _ ->
                startActivity(bluetoothViewModel.stateManager!!.openAppSettings())
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }
}

package com.sleepalfa.dasst25.bluetooth

import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.os.Handler
import android.os.Looper
import android.util.Log

class BleScanner(
    private val bluetoothAdapter: BluetoothAdapter
) {

    var onDeviceFound: ((String) -> Unit)? = null
    var onScanStopped: (() -> Unit)? = null

    private val scanner: BluetoothLeScanner? =
        bluetoothAdapter.bluetoothLeScanner

    private var isScanning = false
    private val handler = Handler(Looper.getMainLooper())
    private val SCAN_DURATION = 30_000L

    fun startScan() {
        if (!bluetoothAdapter.isEnabled) {
            Log.e("BleScanner", "Bluetooth is OFF")
            return
        }

        if (scanner == null || isScanning) return

        Log.d("BleScanner", "Starting BLE scan")
        isScanning = true
        scanner.startScan(scanCallback)

        handler.postDelayed({
            stopScan()
        }, SCAN_DURATION)
    }

    fun stopScan() {
        if (!isScanning) return

        scanner?.stopScan(scanCallback)
        isScanning = false
        Log.d("BleScanner", "Stopped BLE scan")

        onScanStopped?.invoke()
    }

    private val scanCallback = object : ScanCallback() {

        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val name = result.device.name
            if (!name.isNullOrEmpty()) {
                Log.d("BleScanner", "BLE Device Found: $name")
                onDeviceFound?.invoke(name)
            }
        }

        override fun onScanFailed(errorCode: Int) {
            Log.e("BleScanner", "Scan failed: $errorCode")
            isScanning = false
            onScanStopped?.invoke()
        }
    }
}

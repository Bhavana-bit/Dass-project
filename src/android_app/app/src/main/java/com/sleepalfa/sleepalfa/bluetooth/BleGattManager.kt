package com.sleepalfa.sleepalfa.bluetooth

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.util.Log
import java.util.UUID

class BleGattManager(
    private val context: Context,
    private val bluetoothAdapter: BluetoothAdapter
) {
    companion object {
        private const val TAG = "BleGattManager"
    }

    private var gatt: BluetoothGatt? = null
    private var connectedDevice: BluetoothDevice? = null
    private var isConnected = false

    var onConnectionStateChanged: ((Boolean, String?) -> Unit)? = null
    var onCharacteristicRead: ((String, ByteArray) -> Unit)? = null
    var onCharacteristicChanged: ((String, ByteArray) -> Unit)? = null
    var onServiceDiscovered: ((List<String>) -> Unit)? = null
    var onError: ((String) -> Unit)? = null

    @Suppress("MissingPermission")
    fun connectDevice(device: BleDeviceInfo): Boolean {
        val bluetoothDevice = bluetoothAdapter.getRemoteDevice(device.macAddress)
        connectedDevice = bluetoothDevice

        Log.d(TAG, "Connecting to ${device.getDisplayName()} (${device.macAddress})")

        try {
            gatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                bluetoothDevice.connectGatt(
                    context,
                    false,
                    gattCallback,
                    BluetoothDevice.TRANSPORT_LE
                )
            } else {
                bluetoothDevice.connectGatt(context, false, gattCallback)
            }
            return true
        } catch (e: SecurityException) {
            Log.e(TAG, "Security exception during connection: ${e.message}")
            onError?.invoke("Connection failed: ${e.message}")
            return false
        }
    }

    @Suppress("MissingPermission")
    fun disconnect() {
        try {
            gatt?.disconnect()
            gatt?.close()
        } catch (e: SecurityException) {
            Log.e(TAG, "Security exception during disconnect: ${e.message}")
        }
        gatt = null
        isConnected = false
        onConnectionStateChanged?.invoke(false, null)
    }

    fun isConnected(): Boolean = isConnected

    @Suppress("MissingPermission")
    fun readCharacteristic(characteristicUuid: String) {
        val characteristic = findCharacteristic(characteristicUuid)
        if (characteristic != null) {
            gatt?.readCharacteristic(characteristic)
        } else {
            Log.w(TAG, "Characteristic $characteristicUuid not found")
        }
    }

    @Suppress("MissingPermission")
    fun enableNotifications(characteristicUuid: String) {
        val characteristic = findCharacteristic(characteristicUuid)
        if (characteristic != null) {
            gatt?.setCharacteristicNotification(characteristic, true)
            val descriptor = characteristic.getDescriptor(
                UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
            )
            if (descriptor != null) {
                descriptor.value = byteArrayOf(0x01, 0x00)
                gatt?.writeDescriptor(descriptor)
            }
            Log.d(TAG, "Notifications enabled for $characteristicUuid")
        }
    }

    @Suppress("MissingPermission")
    fun enableIndications(characteristicUuid: String) {
        val characteristic = findCharacteristic(characteristicUuid)
        if (characteristic != null) {
            gatt?.setCharacteristicNotification(characteristic, true)
            val descriptor = characteristic.getDescriptor(
                UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
            )
            if (descriptor != null) {
                descriptor.value = byteArrayOf(0x02, 0x00)
                gatt?.writeDescriptor(descriptor)
            }
            Log.d(TAG, "Indications enabled for $characteristicUuid")
        }
    }

    @Suppress("MissingPermission")
    private fun findCharacteristic(uuid: String): BluetoothGattCharacteristic? {
        gatt?.services?.forEach { service ->
            service.characteristics.forEach { characteristic ->
                if (characteristic.uuid.toString() == uuid) {
                    return characteristic
                }
            }
        }
        return null
    }

    private val gattCallback = object : BluetoothGattCallback() {

        @Suppress("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    isConnected = true
                    Log.d(TAG, "Connected to ${gatt.device.name}")
                    onConnectionStateChanged?.invoke(true, null)
                    gatt.discoverServices()
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    isConnected = false
                    Log.d(TAG, "Disconnected from ${gatt.device.name}")
                    onConnectionStateChanged?.invoke(false, null)
                }
                else -> {
                    Log.w(TAG, "Unknown connection state: $newState")
                }
            }
        }

        @Suppress("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                val services = gatt.services
                Log.d(TAG, "Services discovered: ${services.size}")

                val serviceUuids = mutableListOf<String>()
                services.forEach { service ->
                    val serviceUuid = service.uuid.toString()
                    serviceUuids.add(serviceUuid)
                    Log.d(TAG, "Service: $serviceUuid")

                    service.characteristics.forEach { characteristic ->
                        Log.d(TAG, "  Characteristic: ${characteristic.uuid}, Properties: ${characteristic.properties}")
                    }
                }

                onServiceDiscovered?.invoke(serviceUuids)

                enableAllNotifiableCharacteristics(gatt)
            } else {
                Log.e(TAG, "Service discovery failed: $status")
                onError?.invoke("Service discovery failed: $status")
            }
        }

        @Suppress("MissingPermission")
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                val uuid = characteristic.uuid.toString()
                val data = characteristic.value ?: byteArrayOf()
                Log.d(TAG, "Read characteristic $uuid: ${data.size} bytes")
                onCharacteristicRead?.invoke(uuid, data)
            } else {
                Log.e(TAG, "Read failed for ${characteristic.uuid}: $status")
            }
        }

        @Suppress("MissingPermission")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            val uuid = characteristic.uuid.toString()
            val data = characteristic.value ?: byteArrayOf()
            Log.d(TAG, "Characteristic changed $uuid: ${data.size} bytes")
            onCharacteristicChanged?.invoke(uuid, data)
        }

        @Suppress("MissingPermission")
        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: android.bluetooth.BluetoothGattDescriptor, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                Log.d(TAG, "Descriptor written: ${descriptor.uuid}")
            } else {
                Log.e(TAG, "Descriptor write failed: $status")
            }
        }
    }

    @Suppress("MissingPermission")
    private fun enableAllNotifiableCharacteristics(gatt: BluetoothGatt) {
        gatt.services.forEach { service ->
            service.characteristics.forEach { characteristic ->
                val properties = characteristic.properties
                if ((properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
                    enableNotifications(characteristic.uuid.toString())
                }
                if ((properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0) {
                    enableIndications(characteristic.uuid.toString())
                }
            }
        }
    }
}

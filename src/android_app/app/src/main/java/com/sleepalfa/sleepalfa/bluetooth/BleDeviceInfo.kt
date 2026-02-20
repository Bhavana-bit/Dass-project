package com.sleepalfa.sleepalfa.bluetooth

import android.bluetooth.BluetoothClass
import android.bluetooth.le.ScanResult

/**
 * Data class representing a discovered BLE device with all relevant information
 * that can be passed to UI components or other parts of the app.
 */
data class BleDeviceInfo(
    /** Device name (may be null if not advertised) */
    val name: String?,

    /** MAC address of the device */
    val macAddress: String,

    /** Signal strength in dBm */
    val rssi: Int,

    /** Bluetooth device class (if available) */
    val deviceClass: Int?,

    /** Major device class category */
    val majorDeviceClass: Int?,

    /** Device type (classic, BLE, dual, or unknown) */
    val deviceType: DeviceType,

    /** Bonding state with this device */
    val bondState: BondState,

    /** Whether this device is likely a wearable (based on device class or name heuristics) */
    val isLikelyWearable: Boolean,

    /** Manufacturer-specific data from advertisement (if available) */
    val manufacturerData: Map<Int, ByteArray>?,

    /** Service UUIDs advertised by the device */
    val serviceUuids: List<String>?,

    /** Timestamp when device was discovered (System.currentTimeMillis()) */
    val discoveredAt: Long,

    /** TX power level (if advertised) */
    val txPowerLevel: Int?,

    /** Whether the device is connectable */
    val isConnectable: Boolean
) {

    enum class DeviceType {
        CLASSIC,
        BLE,
        DUAL,
        UNKNOWN
    }

    enum class BondState {
        NONE,
        BONDING,
        BONDED
    }

    companion object {
        // Known wearable device name patterns
        private val WEARABLE_NAME_PATTERNS = listOf(
            // Fitbit devices
            Regex("(?i).*fitbit.*"),
            Regex("(?i).*charge.*"),
            Regex("(?i).*versa.*"),
            Regex("(?i).*sense.*"),
            Regex("(?i).*inspire.*"),

            // Garmin devices
            Regex("(?i).*garmin.*"),
            Regex("(?i).*vivoactive.*"),
            Regex("(?i).*forerunner.*"),
            Regex("(?i).*fenix.*"),
            Regex("(?i).*venu.*"),

            // Samsung Galaxy Watch
            Regex("(?i).*galaxy.*watch.*"),
            Regex("(?i).*gear.*"),

            // Dafit/Fireboltt
            Regex("(?i).*dafit.*"),
            Regex("(?i).*fireboltt.*"),
            Regex("(?i).*fire-boltt.*"),

            // Generic wearable patterns
            Regex("(?i).*smart.*band.*"),
            Regex("(?i).*smart.*watch.*"),
            Regex("(?i).*ring.*"),
            Regex("(?i).*oura.*"),
            Regex("(?i).*mi.*band.*"),
            Regex("(?i).*amazfit.*"),
            Regex("(?i).*huawei.*watch.*"),
            Regex("(?i).*honor.*band.*"),
            Regex("(?i).*whoop.*"),
            Regex("(?i).*polar.*"),
            Regex("(?i).*suunto.*"),
            Regex("(?i).*withings.*"),
            Regex("(?i).*fossil.*"),
            Regex("(?i).*ticwatch.*")
        )

        /**
         * Creates a BleDeviceInfo from a ScanResult
         */
        @Suppress("MissingPermission")
        fun fromScanResult(result: ScanResult): BleDeviceInfo {
            val device = result.device
            val scanRecord = result.scanRecord

            val deviceTypeInt = device.type
            val deviceType = when (deviceTypeInt) {
                android.bluetooth.BluetoothDevice.DEVICE_TYPE_CLASSIC -> DeviceType.CLASSIC
                android.bluetooth.BluetoothDevice.DEVICE_TYPE_LE -> DeviceType.BLE
                android.bluetooth.BluetoothDevice.DEVICE_TYPE_DUAL -> DeviceType.DUAL
                else -> DeviceType.UNKNOWN
            }

            val bondState = when (device.bondState) {
                android.bluetooth.BluetoothDevice.BOND_BONDED -> BondState.BONDED
                android.bluetooth.BluetoothDevice.BOND_BONDING -> BondState.BONDING
                else -> BondState.NONE
            }

            val bluetoothClass = device.bluetoothClass
            val majorDeviceClass = bluetoothClass?.majorDeviceClass
            val deviceClassInt = bluetoothClass?.deviceClass

            val name = device.name

            // Check if device is likely a wearable based on device class or name
            val isLikelyWearable = isWearableDevice(name, majorDeviceClass)

            // Extract manufacturer data
            val manufacturerData = scanRecord?.let { record ->
                val data = mutableMapOf<Int, ByteArray>()
                // ScanRecord.getManufacturerSpecificData() returns a SparseArray
                val sparseArray = record.manufacturerSpecificData
                if (sparseArray != null) {
                    for (i in 0 until sparseArray.size()) {
                        val key = sparseArray.keyAt(i)
                        val value = sparseArray.valueAt(i)
                        data[key] = value
                    }
                }
                if (data.isNotEmpty()) data else null
            }

            // Extract service UUIDs
            val serviceUuids = scanRecord?.serviceUuids?.map { it.toString() }

            // Get TX power level
            val txPowerLevel = scanRecord?.txPowerLevel?.let {
                if (it != Int.MIN_VALUE) it else null
            }

            // Check if connectable (available on API 26+)
            val isConnectable = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                result.isConnectable
            } else {
                true // Assume connectable on older APIs
            }

            return BleDeviceInfo(
                name = name,
                macAddress = device.address,
                rssi = result.rssi,
                deviceClass = deviceClassInt,
                majorDeviceClass = majorDeviceClass,
                deviceType = deviceType,
                bondState = bondState,
                isLikelyWearable = isLikelyWearable,
                manufacturerData = manufacturerData,
                serviceUuids = serviceUuids,
                discoveredAt = System.currentTimeMillis(),
                txPowerLevel = txPowerLevel,
                isConnectable = isConnectable
            )
        }

        /**
         * Determines if a device is likely a wearable based on name and device class
         */
        private fun isWearableDevice(name: String?, majorDeviceClass: Int?): Boolean {
            // Check by Bluetooth device class
            if (majorDeviceClass != null) {
                when (majorDeviceClass) {
                    BluetoothClass.Device.Major.WEARABLE -> return true
                    BluetoothClass.Device.Major.HEALTH -> return true
                }
            }

            // Check by name patterns
            if (!name.isNullOrBlank()) {
                for (pattern in WEARABLE_NAME_PATTERNS) {
                    if (pattern.matches(name)) {
                        return true
                    }
                }
            }

            return false
        }
    }

    /**
     * Returns a user-friendly display name
     */
    fun getDisplayName(): String {
        return name ?: "Unknown Device ($macAddress)"
    }

    /**
     * Returns true if the device has a real (non-null, non-blank) advertised name.
     */
    fun hasName(): Boolean = !name.isNullOrBlank()

    /**
     * Returns signal strength as a category
     */
    fun getSignalStrength(): SignalStrength {
        return when {
            rssi >= -50 -> SignalStrength.EXCELLENT
            rssi >= -60 -> SignalStrength.GOOD
            rssi >= -70 -> SignalStrength.FAIR
            else -> SignalStrength.WEAK
        }
    }

    /**
     * Returns a device category based on the major Bluetooth device class.
     * Used to pick an appropriate icon for the device in the UI.
     */
    fun getDeviceCategory(): DeviceCategory {
        when (majorDeviceClass) {
            BluetoothClass.Device.Major.AUDIO_VIDEO -> return DeviceCategory.AUDIO
            BluetoothClass.Device.Major.PHONE       -> return DeviceCategory.PHONE
            BluetoothClass.Device.Major.COMPUTER    -> return DeviceCategory.COMPUTER
            BluetoothClass.Device.Major.WEARABLE    -> return DeviceCategory.WEARABLE
            BluetoothClass.Device.Major.HEALTH      -> return DeviceCategory.HEALTH
            BluetoothClass.Device.Major.PERIPHERAL  -> return DeviceCategory.PERIPHERAL
            BluetoothClass.Device.Major.TOY         -> return DeviceCategory.TOY
        }

        // Fallback to name heuristics if major class is UNCATEGORIZED or null
        val lowerName = name?.lowercase() ?: return DeviceCategory.UNKNOWN

        if (lowerName.contains("headphone") || lowerName.contains("earbud") ||
            lowerName.contains("buds") || lowerName.contains("audio") ||
            lowerName.contains("speaker") || lowerName.contains("wh-") ||
            lowerName.contains("wf-") || lowerName.contains("airpods") ||
            lowerName.contains("bose") || lowerName.contains("jbl") ||
            lowerName.contains("sennheiser") || lowerName.contains("sony") ||
            lowerName.contains("ainulindalë") || lowerName.contains("boult") ||
            lowerName.contains("monitor")) {
            return DeviceCategory.AUDIO
        }

        if (lowerName.contains("watch") || lowerName.contains("band") ||
            lowerName.contains("ring") || lowerName.contains("fitbit") ||
            lowerName.contains("garmin") || lowerName.contains("oura") ||
            lowerName.contains("whoop")) {
            return DeviceCategory.WEARABLE
        }

        if (lowerName.contains("macbook") || lowerName.contains("pc") ||
            lowerName.contains("laptop") || lowerName.contains("desktop") ||
            lowerName.contains("windows") || lowerName.contains("imac")) {
            return DeviceCategory.COMPUTER
        }

        if (lowerName.contains("phone") || lowerName.contains("iphone") ||
            lowerName.contains("pixel") || lowerName.contains("galaxy") ||
            lowerName.contains("oneplus") || lowerName.contains("motorola") ||
            lowerName.contains("narzo")) {
            return DeviceCategory.PHONE
        }

        if (lowerName.contains("keyboard") || lowerName.contains("mouse") ||
            lowerName.contains("trackpad")) {
            return DeviceCategory.PERIPHERAL
        }

        return DeviceCategory.UNKNOWN
    }

    enum class DeviceCategory {
        AUDIO,
        PHONE,
        COMPUTER,
        WEARABLE,
        HEALTH,
        PERIPHERAL,
        TOY,
        UNKNOWN
    }

    enum class SignalStrength {
        EXCELLENT,
        GOOD,
        FAIR,
        WEAK
    }
}

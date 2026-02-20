package com.sleepalfa.sleepalfa

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.sleepalfa.sleepalfa.bluetooth.BleDeviceInfo
import com.sleepalfa.sleepalfa.bluetooth.DeviceFilterManager
import com.sleepalfa.sleepalfa.bluetooth.OuiLookup

/**
 * RecyclerView adapter for the BLE device list.
 *
 * Displays a flat list of device cards. Each card shows a device-category-aware
 * icon, full device name, signal info, MAC, manufacturer, and a connect icon button.
 */
class DeviceAdapter(
    private val onConnectClicked: (BleDeviceInfo) -> Unit
) : RecyclerView.Adapter<DeviceAdapter.DeviceViewHolder>() {

    // ── Data ────────────────────────────────────────────────────────────────

    private val items = mutableListOf<DeviceFilterManager.DeviceListItem>()
    private val allDevices = mutableListOf<BleDeviceInfo>()
    private var connectedMacAddress: String? = null
    private var filterManager: DeviceFilterManager? = null

    // ── Public API ──────────────────────────────────────────────────────────

    fun setFilterManager(manager: DeviceFilterManager) {
        filterManager = manager
    }

    /** Replace the complete raw device list and reprocess. */
    fun updateDevices(newDevices: List<BleDeviceInfo>) {
        allDevices.clear()
        allDevices.addAll(newDevices)
        reprocessAndUpdate()
    }

    /** Add or update a single device from a scan callback. */
    fun addDevice(device: BleDeviceInfo) {
        val existingIndex = allDevices.indexOfFirst { it.macAddress == device.macAddress }
        if (existingIndex != -1) {
            allDevices[existingIndex] = device
        } else {
            allDevices.add(device)
        }
        reprocessAndUpdate()
    }

    /** Reapply current filters (called when user toggles a filter). */
    fun refilter() {
        reprocessAndUpdate()
    }

    fun setConnectedDevice(macAddress: String?) {
        val oldConnected = connectedMacAddress
        connectedMacAddress = macAddress
        items.forEachIndexed { index, item ->
            if (item is DeviceFilterManager.DeviceListItem.Device) {
                if (item.info.macAddress == oldConnected || item.info.macAddress == macAddress) {
                    notifyItemChanged(index)
                }
            }
        }
    }

    /** Returns the total number of raw (unfiltered) devices. */
    fun getRawDeviceCount(): Int = allDevices.size

    /** Returns the number of visible device items. */
    fun getVisibleDeviceCount(): Int = items.size

    // ── RecyclerView overrides ──────────────────────────────────────────────

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DeviceViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_device, parent, false)
        return DeviceViewHolder(view)
    }

    override fun onBindViewHolder(holder: DeviceViewHolder, position: Int) {
        val item = items[position]
        if (item is DeviceFilterManager.DeviceListItem.Device) {
            val isConnected = item.info.macAddress == connectedMacAddress
            holder.bind(item.info, isConnected)
        }
    }

    override fun getItemCount(): Int = items.size

    // ── Internal ────────────────────────────────────────────────────────────

    private fun reprocessAndUpdate() {
        val newItems = filterManager?.process(allDevices)
            ?: allDevices.map { DeviceFilterManager.DeviceListItem.Device(it) }
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    // ── ViewHolder ──────────────────────────────────────────────────────────

    inner class DeviceViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val deviceName: TextView = itemView.findViewById(R.id.deviceName)
        private val deviceRssi: TextView = itemView.findViewById(R.id.deviceRssi)
        private val deviceMac: TextView = itemView.findViewById(R.id.deviceMac)
        private val deviceManufacturer: TextView = itemView.findViewById(R.id.deviceManufacturer)
        private val btnConnect: ImageButton = itemView.findViewById(R.id.btnConnect)
        private val txtConnectedLabel: TextView = itemView.findViewById(R.id.txtConnectedLabel)
        private val imgDeviceType: ImageView = itemView.findViewById(R.id.imgDeviceType)
        private val signalIndicator: View = itemView.findViewById(R.id.signalIndicator)
        private val txtSignalLabel: TextView = itemView.findViewById(R.id.txtSignalLabel)
        private val txtDeviceType: TextView = itemView.findViewById(R.id.txtDeviceType)

        fun bind(device: BleDeviceInfo, isConnected: Boolean) {
            val ctx = itemView.context

            // ── Name ────────────────────────────────────────────────────────
            deviceName.text = device.getDisplayName()

            // ── Signal strength ─────────────────────────────────────────────
            val strength = device.getSignalStrength()
            deviceRssi.text = "${device.rssi} dBm"

            val signalColor: Int
            val signalLabel: String
            when (strength) {
                BleDeviceInfo.SignalStrength.EXCELLENT -> {
                    signalColor = android.R.color.holo_green_dark
                    signalLabel = "Excellent"
                }
                BleDeviceInfo.SignalStrength.GOOD -> {
                    signalColor = android.R.color.holo_green_light
                    signalLabel = "Good"
                }
                BleDeviceInfo.SignalStrength.FAIR -> {
                    signalColor = android.R.color.holo_orange_light
                    signalLabel = "Fair"
                }
                BleDeviceInfo.SignalStrength.WEAK -> {
                    signalColor = android.R.color.holo_red_light
                    signalLabel = "Weak"
                }
            }
            signalIndicator.setBackgroundColor(ContextCompat.getColor(ctx, signalColor))
            txtSignalLabel.text = signalLabel
            txtSignalLabel.setTextColor(ContextCompat.getColor(ctx, signalColor))
            deviceRssi.setTextColor(ContextCompat.getColor(ctx, signalColor))

            // ── MAC + manufacturer ──────────────────────────────────────────
            deviceMac.text = device.macAddress
            val manufacturer = OuiLookup.getManufacturer(device.macAddress)
            if (manufacturer != "Unknown") {
                deviceManufacturer.text = manufacturer
                deviceManufacturer.visibility = View.VISIBLE
            } else {
                deviceManufacturer.visibility = View.GONE
            }

            // ── Device type badge ───────────────────────────────────────────
            val typeLabel = when (device.deviceType) {
                BleDeviceInfo.DeviceType.BLE     -> "BLE"
                BleDeviceInfo.DeviceType.CLASSIC -> "Classic"
                BleDeviceInfo.DeviceType.DUAL    -> "Dual"
                BleDeviceInfo.DeviceType.UNKNOWN -> "Unknown"
            }
            txtDeviceType.text = typeLabel

            // ── Device category icon ────────────────────────────────────────
            val iconRes = when (device.getDeviceCategory()) {
                BleDeviceInfo.DeviceCategory.AUDIO      -> R.drawable.ic_headphones
                BleDeviceInfo.DeviceCategory.PHONE       -> R.drawable.ic_phone
                BleDeviceInfo.DeviceCategory.COMPUTER    -> R.drawable.ic_computer
                BleDeviceInfo.DeviceCategory.WEARABLE    -> R.drawable.ic_watch
                BleDeviceInfo.DeviceCategory.HEALTH      -> R.drawable.ic_health
                BleDeviceInfo.DeviceCategory.PERIPHERAL  -> R.drawable.ic_keyboard
                BleDeviceInfo.DeviceCategory.TOY         -> R.drawable.ic_gamepad
                BleDeviceInfo.DeviceCategory.UNKNOWN     -> R.drawable.ic_bluetooth
            }
            imgDeviceType.setImageResource(iconRes)

            val iconTintColor = when (device.getDeviceCategory()) {
                BleDeviceInfo.DeviceCategory.WEARABLE,
                BleDeviceInfo.DeviceCategory.HEALTH -> ContextCompat.getColor(ctx, android.R.color.holo_orange_dark)
                else -> ContextCompat.getColor(ctx, R.color.purple_500)
            }
            imgDeviceType.setColorFilter(iconTintColor)
            imgDeviceType.contentDescription = "${device.getDeviceCategory().name.lowercase()} device"

            // ── Connect button ──────────────────────────────────────────────
            if (isConnected) {
                btnConnect.visibility = View.GONE
                txtConnectedLabel.visibility = View.VISIBLE
            } else {
                btnConnect.visibility = View.VISIBLE
                txtConnectedLabel.visibility = View.GONE
                val tintColor = if (device.bondState == BleDeviceInfo.BondState.BONDING) {
                    ContextCompat.getColor(ctx, android.R.color.darker_gray)
                } else {
                    ContextCompat.getColor(ctx, R.color.purple_500)
                }
                btnConnect.setColorFilter(tintColor)
                btnConnect.isEnabled = device.bondState != BleDeviceInfo.BondState.BONDING
            }

            btnConnect.setOnClickListener { onConnectClicked(device) }
        }
    }
}

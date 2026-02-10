package com.sleepalfa.sleepalfa

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.sleepalfa.sleepalfa.bluetooth.BleDeviceInfo

class DeviceAdapter(
    private val onConnectClicked: (BleDeviceInfo) -> Unit
) : RecyclerView.Adapter<DeviceAdapter.DeviceViewHolder>() {

    private val devices = mutableListOf<BleDeviceInfo>()
    private var connectedMacAddress: String? = null

    fun updateDevices(newDevices: List<BleDeviceInfo>) {
        devices.clear()
        devices.addAll(newDevices)
        notifyDataSetChanged()
    }

    fun setConnectedDevice(macAddress: String?) {
        val oldConnected = connectedMacAddress
        connectedMacAddress = macAddress
        
        devices.forEachIndexed { index, device ->
            if (device.macAddress == oldConnected || device.macAddress == macAddress) {
                notifyItemChanged(index)
            }
        }
    }

    fun addDevice(device: BleDeviceInfo) {
        val existingIndex = devices.indexOfFirst { it.macAddress == device.macAddress }
        if (existingIndex != -1) {
            devices[existingIndex] = device
            notifyItemChanged(existingIndex)
        } else {
            devices.add(device)
            notifyItemInserted(devices.size - 1)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DeviceViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_device, parent, false)
        return DeviceViewHolder(view)
    }

    override fun onBindViewHolder(holder: DeviceViewHolder, position: Int) {
        val device = devices[position]
        holder.bind(device, device.macAddress == connectedMacAddress)
    }

    override fun getItemCount(): Int = devices.size

    inner class DeviceViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val deviceName: TextView = itemView.findViewById(R.id.deviceName)
        private val deviceRssi: TextView = itemView.findViewById(R.id.deviceRssi)
        private val deviceMac: TextView = itemView.findViewById(R.id.deviceMac)
        private val btnConnect: Button = itemView.findViewById(R.id.btnConnect)
        private val imgDeviceType: ImageView = itemView.findViewById(R.id.imgDeviceType)

        fun bind(device: BleDeviceInfo, isConnected: Boolean) {
            deviceName.text = device.getDisplayName()
            deviceRssi.text = "RSSI: ${device.rssi} dBm"
            deviceMac.text = "${device.macAddress} (${device.bondState})"
            
            // Set icon based on whether it's likely a wearable (Ring/Watch)
            if (device.isLikelyWearable) {
                imgDeviceType.setImageResource(android.R.drawable.btn_star_big_on) // Placeholder for Ring/Wearable
                imgDeviceType.setColorFilter(ContextCompat.getColor(itemView.context, android.R.color.holo_orange_dark))
            } else {
                imgDeviceType.setImageResource(android.R.drawable.ic_menu_help)
                imgDeviceType.setColorFilter(ContextCompat.getColor(itemView.context, android.R.color.darker_gray))
            }
            
            if (isConnected) {
                btnConnect.text = "Connected"
                btnConnect.isEnabled = false
                btnConnect.setTextColor(ContextCompat.getColor(itemView.context, android.R.color.holo_green_dark))
            } else {
                val actionText = when (device.bondState) {
                    BleDeviceInfo.BondState.BONDED -> "Connect"
                    BleDeviceInfo.BondState.BONDING -> "Pairing..."
                    else -> "Pair & Connect"
                }
                btnConnect.text = actionText
                btnConnect.isEnabled = device.bondState != BleDeviceInfo.BondState.BONDING
                btnConnect.setTextColor(ContextCompat.getColor(itemView.context, R.color.purple_500))
            }
            
            btnConnect.setOnClickListener {
                onConnectClicked(device)
            }
        }
    }
}

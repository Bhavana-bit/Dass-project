package com.sleepalfa.sleepalfa

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.sleepalfa.sleepalfa.bluetooth.BleDeviceInfo

class DeviceAdapter(
    private val onConnectClicked: (BleDeviceInfo) -> Unit
) : RecyclerView.Adapter<DeviceAdapter.DeviceViewHolder>() {

    private val devices = mutableListOf<BleDeviceInfo>()

    fun updateDevices(newDevices: List<BleDeviceInfo>) {
        devices.clear()
        devices.addAll(newDevices)
        notifyDataSetChanged()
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
        holder.bind(devices[position])
    }

    override fun getItemCount(): Int = devices.size

    inner class DeviceViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val deviceName: TextView = itemView.findViewById(R.id.deviceName)
        private val deviceRssi: TextView = itemView.findViewById(R.id.deviceRssi)
        private val deviceMac: TextView = itemView.findViewById(R.id.deviceMac)
        private val btnConnect: Button = itemView.findViewById(R.id.btnConnect)

        fun bind(device: BleDeviceInfo) {
            deviceName.text = device.getDisplayName()
            deviceRssi.text = itemView.context.getString(
                R.string.no_ble_support // Reusing strings for RSSI display if needed, but ideally would have a dedicated string
            ).let { "RSSI: ${device.rssi} dBm" } // Keeping it simple for now as requested
            deviceMac.text = device.macAddress
            
            btnConnect.setOnClickListener {
                onConnectClicked(device)
            }
        }
    }
}

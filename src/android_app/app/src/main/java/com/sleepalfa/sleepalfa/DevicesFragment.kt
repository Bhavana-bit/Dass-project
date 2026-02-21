package com.sleepalfa.sleepalfa

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.navigation.fragment.findNavController
import com.google.android.material.card.MaterialCardView
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.sleepalfa.sleepalfa.bluetooth.BleGattManager

/**
 * Shows the currently connected BLE device(s) and a button to navigate
 * to the scanner to add a new device.
 */
class DevicesFragment : Fragment() {

    private val bluetoothViewModel: BluetoothViewModel by activityViewModels()

    private lateinit var txtNoDevices: TextView
    private lateinit var cardConnectedDevice: MaterialCardView
    private lateinit var txtConnectedDeviceName: TextView
    private lateinit var btnDisconnect: com.google.android.material.button.MaterialButton
    private lateinit var fabAddDevice: ExtendedFloatingActionButton

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.fragment_devices, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        txtNoDevices = view.findViewById(R.id.txt_no_devices)
        cardConnectedDevice = view.findViewById(R.id.card_connected_device)
        txtConnectedDeviceName = view.findViewById(R.id.txt_connected_device_name)
        btnDisconnect = view.findViewById(R.id.btn_disconnect)
        fabAddDevice = view.findViewById(R.id.fab_add_device)

        // ── Observe connection state ─────────────────────────────────────
        bluetoothViewModel.connectionState.observe(viewLifecycleOwner) { state ->
            updateUi(state)
        }

        bluetoothViewModel.connectedDevice.observe(viewLifecycleOwner) { device ->
            txtConnectedDeviceName.text = device?.getDisplayName() ?: ""
        }

        // ── Actions ──────────────────────────────────────────────────────
        btnDisconnect.setOnClickListener {
            bluetoothViewModel.disconnect()
        }

        fabAddDevice.setOnClickListener {
            findNavController().navigate(R.id.action_devices_to_scanner)
        }
    }

    private fun updateUi(state: BleGattManager.ConnectionState) {
        when (state) {
            BleGattManager.ConnectionState.CONNECTED -> {
                cardConnectedDevice.visibility = View.VISIBLE
                txtNoDevices.visibility = View.GONE
            }
            else -> {
                cardConnectedDevice.visibility = View.GONE
                txtNoDevices.visibility = View.VISIBLE
            }
        }
    }
}

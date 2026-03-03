package com.sleepalfa.sleepalfa.util

import android.content.Context
import android.content.Intent
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.sleepalfa.sleepalfa.R
import com.sleepalfa.sleepalfa.bluetooth.BleGattManager

/**
 * Reusable pre-flight connection checks.
 *
 * Before any action that requires the ring to be actively connected over BLE,
 * call one of the [requireConnectedRing] overloads. If the ring is **not**
 * connected, an [AlertDialog] is shown offering to take the user to the
 * Devices / Scanner screen.
 */
object ConnectionPreflight {

    /**
     * Fragment version – uses the Navigation Component global action to
     * jump to the Devices screen.
     *
     * @return `true` if the ring is connected and the caller may proceed.
     */
    fun requireConnectedRing(
        fragment: Fragment,
        connectionState: BleGattManager.ConnectionState?
    ): Boolean {
        if (connectionState == BleGattManager.ConnectionState.CONNECTED) return true

        AlertDialog.Builder(fragment.requireContext())
            .setTitle(R.string.ring_not_connected_title)
            .setMessage(R.string.ring_not_connected_message)
            .setPositiveButton(R.string.go_to_devices) { dialog, _ ->
                dialog.dismiss()
                fragment.findNavController().navigate(R.id.action_global_devices)
            }
            .setNegativeButton(R.string.not_now) { dialog, _ -> dialog.dismiss() }
            .show()

        return false
    }

    /**
     * Activity version – for standalone activities that don't use the
     * Navigation Component (e.g. [HomeActivity], [HealthDataActivity]).
     *
     * @param navigateIntent An [Intent] that opens the connection screen.
     *                       Pass `null` to simply show a message with no
     *                       navigation option.
     */
    fun requireConnectedRing(
        context: Context,
        isConnected: Boolean,
        navigateIntent: Intent? = null
    ): Boolean {
        if (isConnected) return true

        val builder = AlertDialog.Builder(context)
            .setTitle(R.string.ring_not_connected_title)
            .setMessage(R.string.ring_not_connected_message)

        if (navigateIntent != null) {
            builder.setPositiveButton(R.string.go_to_devices) { dialog, _ ->
                dialog.dismiss()
                context.startActivity(navigateIntent)
            }
        }

        builder.setNegativeButton(R.string.not_now) { dialog, _ -> dialog.dismiss() }
            .show()

        return false
    }
}



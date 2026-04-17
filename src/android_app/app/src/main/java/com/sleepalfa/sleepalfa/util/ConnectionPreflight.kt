package com.sleepalfa.sleepalfa.util

import android.content.Context
import android.content.Intent
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.sleepalfa.sleepalfa.R
import com.sleepalfa.sleepalfa.bluetooth.BleGattManager

/**
 * "Is the ring actually connected?" gate. If not, shows a dialog that can
 * jump the user to the Devices screen and returns false so the caller can
 * abort the action.
 */
object ConnectionPreflight {

    /** Fragment variant — navigates via the Navigation Component. */
    fun requireConnectedRing(
        fragment: Fragment,
        connectionState: BleGattManager.ConnectionState?
    ): Boolean {
        if (connectionState == BleGattManager.ConnectionState.CONNECTED) return true
        showNotConnectedDialog(fragment.requireContext()) {
            fragment.findNavController().navigate(R.id.action_global_devices)
        }
        return false
    }

    /** Activity variant — pass [navigateIntent] to offer navigation, or null for a plain message. */
    fun requireConnectedRing(
        context: Context,
        isConnected: Boolean,
        navigateIntent: Intent? = null
    ): Boolean {
        if (isConnected) return true
        showNotConnectedDialog(
            context,
            navigate = navigateIntent?.let { intent -> { context.startActivity(intent) } }
        )
        return false
    }

    // ── Internals ───────────────────────────────────────────────

    private fun showNotConnectedDialog(context: Context, navigate: (() -> Unit)?) {
        val builder = AlertDialog.Builder(context)
            .setTitle(R.string.ring_not_connected_title)
            .setMessage(R.string.ring_not_connected_message)
            .setNegativeButton(R.string.not_now) { d, _ -> d.dismiss() }

        if (navigate != null) {
            builder.setPositiveButton(R.string.go_to_devices) { d, _ ->
                d.dismiss()
                navigate()
            }
        }
        builder.show()
    }
}

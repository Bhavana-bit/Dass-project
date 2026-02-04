package com.sleepalfa.dasst25

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.sleepalfa.dasst25.bluetooth.BleScanner

class HomeActivity : AppCompatActivity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var bleScanner: BleScanner

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)

        if (!prefs.getBoolean(KEY_LOGGED_IN, false)) {
            navigateToLogin()
            return
        }

        setContentView(R.layout.activity_home)

        val email = prefs.getString(KEY_EMAIL, null)
        val welcomeText = findViewById<TextView>(R.id.text_welcome)
        welcomeText.text = if (email.isNullOrBlank()) {
            getString(R.string.welcome_user)
        } else {
            getString(R.string.welcome_user_named, email)
        }

        val logoutButton = findViewById<Button>(R.id.button_logout)
        logoutButton.setOnClickListener {
            prefs.edit { putBoolean(KEY_LOGGED_IN, false) }
            navigateToLogin()
        }

        val scanButton = findViewById<Button>(R.id.btnScan)
        val devicesText = findViewById<TextView>(R.id.txtDevices)

        val bluetoothManager =
            getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        val bluetoothAdapter = bluetoothManager.adapter

        bleScanner = BleScanner(bluetoothAdapter)

        // ✅ show found devices (optional but good)
        bleScanner.onDeviceFound = { deviceName ->
            runOnUiThread {
                devicesText.append("\n• $deviceName")
            }
        }

        // ✅ THIS WAS MISSING
        bleScanner.onScanStopped = {
            runOnUiThread {
                devicesText.text = "Stopped"
            }
        }

        scanButton.setOnClickListener {

            if (!hasBluetoothPermission()) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.BLUETOOTH_SCAN),
                    101
                )
                return@setOnClickListener
            }

            devicesText.text = "Scanning for BLE devices..."
            bleScanner.startScan()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        bleScanner.stopScan()
    }

    private fun hasBluetoothPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.BLUETOOTH_SCAN
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun navigateToLogin() {
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }

    companion object {
        private const val PREFS_NAME = "auth_prefs"
        private const val KEY_EMAIL = "email"
        private const val KEY_LOGGED_IN = "logged_in"
    }
}

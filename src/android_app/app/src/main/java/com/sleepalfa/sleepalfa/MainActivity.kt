package com.sleepalfa.sleepalfa

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.NavController
import androidx.navigation.NavOptions
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.AppBarConfiguration
import androidx.navigation.ui.navigateUp
import androidx.navigation.ui.setupActionBarWithNavController
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.firebase.auth.ktx.auth
import com.google.firebase.ktx.Firebase
import com.sleepalfa.sleepalfa.permissions.PermissionManager

class MainActivity : AppCompatActivity() {

    private lateinit var appBarConfiguration: AppBarConfiguration
    private lateinit var navController: NavController
    lateinit var bluetoothViewModel: BluetoothViewModel
        private set
    lateinit var permissionManager: PermissionManager
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Auth guard
        val currentUser = Firebase.auth.currentUser
        if (currentUser == null) {
            navigateToLogin()
            return
        }

        setContentView(R.layout.activity_main)

        // ── Toolbar ─────────────────────────────────────────────────────────
        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)

        // ── Bottom Navigation + NavController ───────────────────────────────
        val bottomNav = findViewById<BottomNavigationView>(R.id.bottom_nav)

        val navHostFragment = supportFragmentManager
            .findFragmentById(R.id.nav_host_fragment) as NavHostFragment
        navController = navHostFragment.navController

        // Top-level destinations (show title, no back arrow)
        appBarConfiguration = AppBarConfiguration(
            setOf(R.id.nav_home, R.id.nav_sleep_coach, R.id.nav_devices, R.id.nav_profile)
        )
        setupActionBarWithNavController(navController, appBarConfiguration)

        // Custom bottom nav handling — avoids state saving so Scanner doesn't
        // persist across tab switches.
        bottomNav.setOnItemSelectedListener { item ->
            val options = NavOptions.Builder()
                .setLaunchSingleTop(true)
                .setPopUpTo(navController.graph.startDestinationId, inclusive = false)
                .build()
            try {
                navController.navigate(item.itemId, null, options)
                true
            } catch (_: IllegalArgumentException) {
                false
            }
        }

        bottomNav.setOnItemReselectedListener { item ->
            navController.popBackStack(item.itemId, inclusive = false)
        }

        // Keep bottom nav highlight in sync (Scanner → Devices, HealthData → Profile)
        navController.addOnDestinationChangedListener { _, destination, _ ->
            val tabId = when (destination.id) {
                R.id.nav_scanner -> R.id.nav_devices
                R.id.nav_health_data -> R.id.nav_profile
                else -> destination.id
            }
            bottomNav.menu.findItem(tabId)?.isChecked = true
        }

        // ── BluetoothViewModel (shared with all fragments) ─────────────────
        bluetoothViewModel = ViewModelProvider(this)[BluetoothViewModel::class.java]
        bluetoothViewModel.initialize(this)

        // ── PermissionManager (shared with fragments) ───────────────────
        permissionManager = PermissionManager(this)
        permissionManager.initialize()
    }

    override fun onSupportNavigateUp(): Boolean {
        return navController.navigateUp(appBarConfiguration) || super.onSupportNavigateUp()
    }

    private fun navigateToLogin() {
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }
}

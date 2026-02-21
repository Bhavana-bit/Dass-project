package com.sleepalfa.sleepalfa

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.NavController
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.AppBarConfiguration
import androidx.navigation.ui.navigateUp
import androidx.navigation.ui.setupActionBarWithNavController
import androidx.navigation.ui.setupWithNavController
import com.google.android.material.navigation.NavigationView
import com.google.firebase.auth.ktx.auth
import com.google.firebase.ktx.Firebase
import com.sleepalfa.sleepalfa.permissions.PermissionManager

class MainActivity : AppCompatActivity() {

    private lateinit var appBarConfiguration: AppBarConfiguration
    private lateinit var navController: NavController
    private lateinit var drawerLayout: DrawerLayout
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

        // ── Drawer + Navigation ─────────────────────────────────────────────
        drawerLayout = findViewById(R.id.drawer_layout)
        val navView = findViewById<NavigationView>(R.id.nav_view)

        val navHostFragment = supportFragmentManager
            .findFragmentById(R.id.nav_host_fragment) as NavHostFragment
        navController = navHostFragment.navController

        // Top-level destinations (show hamburger icon, not back arrow)
        appBarConfiguration = AppBarConfiguration(
            setOf(R.id.nav_home, R.id.nav_devices, R.id.nav_health_data),
            drawerLayout
        )
        setupActionBarWithNavController(navController, appBarConfiguration)
        navView.setupWithNavController(navController)

        // ── Nav header: show user email ─────────────────────────────────────
        val headerView = navView.getHeaderView(0)
        val headerEmail = headerView.findViewById<TextView>(R.id.nav_header_email)
        headerEmail.text = currentUser.email ?: "Welcome"

        // ── Handle logout (not a navigation destination) ────────────────────
        navView.setNavigationItemSelectedListener { menuItem ->
            when (menuItem.itemId) {
                R.id.nav_logout -> {
                    Firebase.auth.signOut()
                    navigateToLogin()
                    true
                }
                else -> {
                    // Let NavigationUI handle the standard destinations
                    val handled = androidx.navigation.ui.NavigationUI
                        .onNavDestinationSelected(menuItem, navController)
                    if (handled) {
                        drawerLayout.closeDrawer(GravityCompat.START)
                    }
                    handled
                }
            }
        }

        // ── BluetoothViewModel (shared with all fragments) ─────────────────
        bluetoothViewModel = ViewModelProvider(this)[BluetoothViewModel::class.java]
        bluetoothViewModel.initialize(this)

        // ── PermissionManager (shared with fragments) ───────────────────
        permissionManager = PermissionManager(this)
        permissionManager.initialize()

        // ── Back press: close drawer if open ────────────────────────────
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (drawerLayout.isDrawerOpen(GravityCompat.START)) {
                    drawerLayout.closeDrawer(GravityCompat.START)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })
    }

    override fun onSupportNavigateUp(): Boolean {
        return navController.navigateUp(appBarConfiguration) || super.onSupportNavigateUp()
    }

    private fun navigateToLogin() {
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }
}

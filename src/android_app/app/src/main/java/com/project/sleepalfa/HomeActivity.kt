package com.project.sleepalfa

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit

class HomeActivity : AppCompatActivity() {

    private lateinit var prefs: SharedPreferences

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
        if (email.isNullOrBlank()) {
            welcomeText.text = getString(R.string.welcome_user)
        } else {
            welcomeText.text = getString(R.string.welcome_user_named, email)
        }

        val logoutButton = findViewById<Button>(R.id.button_logout)
        logoutButton.setOnClickListener {
            prefs.edit { putBoolean(KEY_LOGGED_IN, false) }
            navigateToLogin()
        }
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

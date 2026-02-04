package com.sleepalfa.sleepalfa

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import java.security.MessageDigest

class LoginActivity : AppCompatActivity() {

    private lateinit var prefs: SharedPreferences
    private var isLoginMode = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)

        if (prefs.getBoolean(KEY_LOGGED_IN, false)) {
            navigateToHome()
            return
        }

        setContentView(R.layout.activity_login)

        val emailInput = findViewById<EditText>(R.id.input_email)
        val passwordInput = findViewById<EditText>(R.id.input_password)
        val actionButton = findViewById<Button>(R.id.button_primary)
        val toggleText = findViewById<TextView>(R.id.text_toggle_mode)

        updateUi(actionButton, toggleText)

        toggleText.setOnClickListener {
            isLoginMode = !isLoginMode
            updateUi(actionButton, toggleText)
        }

        actionButton.setOnClickListener {
            val email = emailInput.text.toString().trim()
            val password = passwordInput.text.toString().trim()

            if (email.isEmpty() || password.isEmpty()) {
                showMessage(getString(R.string.error_empty_fields))
                return@setOnClickListener
            }

            if (isLoginMode) {
                val savedEmail = prefs.getString(KEY_EMAIL, null)
                val savedHash = prefs.getString(KEY_PASSWORD_HASH, null)
                if (savedEmail == null || savedHash == null) {
                    showMessage(getString(R.string.error_no_account))
                    return@setOnClickListener
                }

                if (email == savedEmail && hash(password) == savedHash) {
                    prefs.edit { putBoolean(KEY_LOGGED_IN, true) }
                    navigateToHome()
                } else {
                    showMessage(getString(R.string.error_invalid_credentials))
                }
            } else {
                prefs.edit {
                    putString(KEY_EMAIL, email)
                    putString(KEY_PASSWORD_HASH, hash(password))
                    putBoolean(KEY_LOGGED_IN, true)
                }
                navigateToHome()
            }
        }
    }

    private fun updateUi(actionButton: Button, toggleText: TextView) {
        if (isLoginMode) {
            actionButton.text = getString(R.string.login)
            toggleText.text = getString(R.string.no_account_sign_up)
        } else {
            actionButton.text = getString(R.string.sign_up)
            toggleText.text = getString(R.string.have_account_log_in)
        }
    }

    private fun navigateToHome() {
        startActivity(Intent(this, HomeActivity::class.java))
        finish()
    }

    private fun showMessage(message: String) {
        val statusText = findViewById<TextView>(R.id.text_status)
        statusText.text = message
    }

    private fun hash(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest(input.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val PREFS_NAME = "auth_prefs"
        private const val KEY_EMAIL = "email"
        private const val KEY_PASSWORD_HASH = "password_hash"
        private const val KEY_LOGGED_IN = "logged_in"
    }
}

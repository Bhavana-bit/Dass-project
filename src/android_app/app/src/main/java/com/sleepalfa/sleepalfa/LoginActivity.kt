package com.sleepalfa.sleepalfa

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.ktx.auth
import com.google.firebase.ktx.Firebase

class LoginActivity : AppCompatActivity() {

    // Firebase Authentication instance
    private lateinit var auth: FirebaseAuth

    // Toggle to track if user is trying to Login or Sign Up
    private var isLoginMode = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        auth = Firebase.auth

        // 1. Remove statusText from here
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
                Toast.makeText(this, "Please enter email and password", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            if (isLoginMode) {
                auth.signInWithEmailAndPassword(email, password)
                    .addOnCompleteListener(this) { task ->
                        if (task.isSuccessful) {
                            navigateToHome()
                        } else {
                            // Display error in a Toast only
                            val message = task.exception?.localizedMessage ?: "Authentication failed."
                            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                        }
                    }
            } else {
                auth.createUserWithEmailAndPassword(email, password)
                    .addOnCompleteListener(this) { task ->
                        if (task.isSuccessful) {
                            navigateToHome()
                        } else {
                            // Display error in a Toast only
                            val message = task.exception?.localizedMessage ?: "Registration failed."
                            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                        }
                    }
            }
        }
    }

    // Update this helper function to remove statusText argument
    private fun updateUi(actionButton: Button, toggleText: TextView) {
        if (isLoginMode) {
            actionButton.text = getString(R.string.login)
            toggleText.text = getString(R.string.no_account_sign_up)
        } else {
            actionButton.text = getString(R.string.sign_up)
            toggleText.text = getString(R.string.have_account_log_in)
        }
    }

    // 5. Check if user is already logged in when app opens
    override fun onStart() {
        super.onStart()
        val currentUser = auth.currentUser
        if (currentUser != null) {
            navigateToHome()
        }
    }

    // Helper to change button text based on mode
    private fun updateUi(actionButton: Button, toggleText: TextView, statusText: TextView) {
        if (isLoginMode) {
            statusText.text = "Login"
            actionButton.text = getString(R.string.login)
            toggleText.text = getString(R.string.no_account_sign_up)
        } else {
            statusText.text = "Create Account"
            actionButton.text = getString(R.string.sign_up)
            toggleText.text = getString(R.string.have_account_log_in)
        }
    }

    // Helper to go to Home Screen
    private fun navigateToHome() {
        startActivity(Intent(this, HomeActivity::class.java))
        finish() // Closes LoginActivity so back button doesn't return here
    }
}
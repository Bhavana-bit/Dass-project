package com.sleepalfa.sleepalfa

import android.content.Intent
import android.os.Bundle
import android.util.Patterns
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.ktx.auth
import com.google.firebase.ktx.Firebase

class LoginActivity : AppCompatActivity() {

    // Firebase Authentication instance
    private lateinit var auth: FirebaseAuth

    // Toggle to track if user is trying to Login or Sign Up
    private var isLoginMode = true

    // Loading dialog
    private var loadingDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        auth = Firebase.auth

        // 1. Remove statusText from here
        val emailInput = findViewById<EditText>(R.id.input_email)
        val passwordInput = findViewById<EditText>(R.id.input_password)
        val actionButton = findViewById<Button>(R.id.button_primary)
        val toggleText = findViewById<TextView>(R.id.text_toggle_mode)
        val emailErrorText = findViewById<TextView>(R.id.text_email_error)
        val passwordErrorText = findViewById<TextView>(R.id.text_password_error)

        updateUi(actionButton, toggleText)

        toggleText.setOnClickListener {
            isLoginMode = !isLoginMode
            updateUi(actionButton, toggleText)
            clearFieldErrors(emailErrorText, passwordErrorText)
        }

        actionButton.setOnClickListener {
            val email = emailInput.text.toString().trim()
            val password = passwordInput.text.toString().trim()

            clearFieldErrors(emailErrorText, passwordErrorText)

            var hasError = false
            if (email.isEmpty()) {
                showFieldError(emailErrorText, getString(R.string.error_email_required))
                hasError = true
            } else if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
                showFieldError(emailErrorText, getString(R.string.error_invalid_email_format))
                hasError = true
            }

            if (password.isEmpty()) {
                showFieldError(passwordErrorText, getString(R.string.error_password_required))
                hasError = true
            } else if (!isLoginMode && password.length < 6) {
                showFieldError(passwordErrorText, getString(R.string.error_weak_password))
                hasError = true
            }

            if (hasError) {
                return@setOnClickListener
            }

            if (isLoginMode) {
                showLoadingDialog(getString(R.string.logging_in))
                auth.signInWithEmailAndPassword(email, password)
                    .addOnCompleteListener(this) { task ->
                        dismissLoadingDialog()
                        if (task.isSuccessful) {
                            navigateToHome()
                        } else {
                            val exception = task.exception
                            when (exception) {
                                is FirebaseAuthInvalidUserException -> {
                                    showFieldError(emailErrorText, getString(R.string.error_no_account))
                                }
                                is FirebaseAuthInvalidCredentialsException -> {
                                    when (exception.errorCode) {
                                        "ERROR_INVALID_EMAIL" -> showFieldError(
                                            emailErrorText,
                                            getString(R.string.error_invalid_email_format)
                                        )
                                        "ERROR_WRONG_PASSWORD" -> showFieldError(
                                            passwordErrorText,
                                            getString(R.string.error_invalid_credentials)
                                        )
                                        else -> showFieldError(
                                            passwordErrorText,
                                            getString(R.string.error_invalid_credentials)
                                        )
                                    }
                                }
                                else -> {
                                    val message = exception?.localizedMessage ?: "Authentication failed."
                                    Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
            } else {
                showLoadingDialog(getString(R.string.creating_account))
                auth.createUserWithEmailAndPassword(email, password)
                    .addOnCompleteListener(this) { task ->
                        dismissLoadingDialog()
                        if (task.isSuccessful) {
                            navigateToHome()
                        } else {
                            val exception = task.exception
                            when (exception) {
                                is FirebaseAuthWeakPasswordException -> showFieldError(
                                    passwordErrorText,
                                    getString(R.string.error_weak_password)
                                )
                                is FirebaseAuthInvalidCredentialsException -> showFieldError(
                                    emailErrorText,
                                    getString(R.string.error_invalid_email_format)
                                )
                                is FirebaseAuthUserCollisionException -> showFieldError(
                                    emailErrorText,
                                    getString(R.string.error_email_in_use)
                                )
                                else -> {
                                    val message = exception?.localizedMessage ?: "Registration failed."
                                    Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
            }
        }
    }

    private fun showFieldError(textView: TextView, message: String) {
        textView.text = message
        textView.visibility = View.VISIBLE
    }

    private fun clearFieldErrors(emailErrorText: TextView, passwordErrorText: TextView) {
        emailErrorText.text = ""
        emailErrorText.visibility = View.GONE
        passwordErrorText.text = ""
        passwordErrorText.visibility = View.GONE
    }

    private fun showLoadingDialog(message: String) {
        dismissLoadingDialog() // Ensure any previous dialog is dismissed
        loadingDialog = AlertDialog.Builder(this)
            .setMessage(message)
            .setCancelable(false)
            .create()
        loadingDialog?.show()
    }

    private fun dismissLoadingDialog() {
        loadingDialog?.dismiss()
        loadingDialog = null
    }

    override fun onDestroy() {
        super.onDestroy()
        dismissLoadingDialog()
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


    // Helper to go to Home Screen
    private fun navigateToHome() {
        startActivity(Intent(this, HomeActivity::class.java))
        finish() // Closes LoginActivity so back button doesn't return here
    }
}
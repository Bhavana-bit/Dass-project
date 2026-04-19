package com.sleepalfa.sleepalfa

import android.content.Intent
import android.os.Bundle
import android.util.Patterns
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.ktx.auth
import com.google.firebase.auth.userProfileChangeRequest
import com.google.firebase.ktx.Firebase
import com.sleepalfa.sleepalfa.data.FirestoreUserRepository
import kotlinx.coroutines.launch

class LoginActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth
    private var isLoginMode = true
    private var loadingDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        // Show the SleepAlfa splash screen, then swap to the regular app theme
        // (defined by `postSplashScreenTheme` in Theme.SleepAlfa.Splash).
        installSplashScreen()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        auth = Firebase.auth

        val usernameLayout = findViewById<TextInputLayout>(R.id.layout_username)
        val usernameInput = findViewById<TextInputEditText>(R.id.input_username)
        val emailInput = findViewById<TextInputEditText>(R.id.input_email)
        val passwordInput = findViewById<TextInputEditText>(R.id.input_password)
        val confirmPasswordLayout = findViewById<TextInputLayout>(R.id.layout_confirm_password)
        val confirmPasswordInput = findViewById<TextInputEditText>(R.id.input_confirm_password)
        val actionButton = findViewById<Button>(R.id.button_primary)
        val toggleText = findViewById<TextView>(R.id.text_toggle_mode)
        val usernameErrorText = findViewById<TextView>(R.id.text_username_error)
        val emailErrorText = findViewById<TextView>(R.id.text_email_error)
        val passwordErrorText = findViewById<TextView>(R.id.text_password_error)
        val confirmPasswordErrorText = findViewById<TextView>(R.id.text_confirm_password_error)

        updateUi(actionButton, toggleText, usernameLayout, confirmPasswordLayout)

        toggleText.setOnClickListener {
            isLoginMode = !isLoginMode
            updateUi(actionButton, toggleText, usernameLayout, confirmPasswordLayout)
            clearAllErrors(usernameErrorText, emailErrorText, passwordErrorText, confirmPasswordErrorText)
        }

        actionButton.setOnClickListener {
            val username = usernameInput.text.toString().trim()
            val email = emailInput.text.toString().trim()
            val password = passwordInput.text.toString().trim()
            val confirmPassword = confirmPasswordInput.text.toString().trim()

            clearAllErrors(usernameErrorText, emailErrorText, passwordErrorText, confirmPasswordErrorText)

            var hasError = false

            // Username validation (sign-up only)
            if (!isLoginMode && username.isEmpty()) {
                showFieldError(usernameErrorText, getString(R.string.error_username_required))
                hasError = true
            }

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

            // Confirm password validation (sign-up only)
            if (!isLoginMode) {
                if (confirmPassword.isEmpty()) {
                    showFieldError(confirmPasswordErrorText, getString(R.string.error_confirm_password_required))
                    hasError = true
                } else if (password != confirmPassword) {
                    showFieldError(confirmPasswordErrorText, getString(R.string.error_passwords_dont_match))
                    hasError = true
                }
            }

            if (hasError) return@setOnClickListener

            if (isLoginMode) {
                performLogin(email, password, emailErrorText, passwordErrorText)
            } else {
                performSignUp(username, email, password, usernameErrorText, emailErrorText, passwordErrorText)
            }
        }
    }

    private fun performLogin(
        email: String, password: String,
        emailErrorText: TextView, passwordErrorText: TextView
    ) {
        showLoadingDialog(getString(R.string.logging_in))
        auth.signInWithEmailAndPassword(email, password)
            .addOnCompleteListener(this) { task ->
                dismissLoadingDialog()
                if (task.isSuccessful) {
                    navigateAfterAuth(isNewUser = false)
                } else {
                    when (val exception = task.exception) {
                        is FirebaseAuthInvalidUserException ->
                            showFieldError(emailErrorText, getString(R.string.error_no_account))
                        is FirebaseAuthInvalidCredentialsException -> {
                            when (exception.errorCode) {
                                "ERROR_INVALID_EMAIL" -> showFieldError(
                                    emailErrorText, getString(R.string.error_invalid_email_format)
                                )
                                else -> showFieldError(
                                    passwordErrorText, getString(R.string.error_invalid_credentials)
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
    }

    private fun performSignUp(
        username: String, email: String, password: String,
        usernameErrorText: TextView, emailErrorText: TextView, passwordErrorText: TextView
    ) {
        showLoadingDialog(getString(R.string.creating_account))
        auth.createUserWithEmailAndPassword(email, password)
            .addOnCompleteListener(this) { task ->
                dismissLoadingDialog()
                if (task.isSuccessful) {
                    // Set display name on Firebase Auth profile
                    val profileUpdates = userProfileChangeRequest { displayName = username }
                    auth.currentUser?.updateProfile(profileUpdates)

                    // Create Firestore profile with username
                    lifecycleScope.launch {
                        try {
                            FirestoreUserRepository.createInitialProfile(email, username)
                        } catch (_: Exception) { }
                    }

                    // Mark as needing onboarding
                    AppPreferences.setOnboardingComplete(this, false)
                    AppPreferences.setDeviceSetupComplete(this, false)

                    navigateAfterAuth(isNewUser = true)
                } else {
                    when (val exception = task.exception) {
                        is FirebaseAuthWeakPasswordException -> showFieldError(
                            passwordErrorText, getString(R.string.error_weak_password)
                        )
                        is FirebaseAuthInvalidCredentialsException -> showFieldError(
                            emailErrorText, getString(R.string.error_invalid_email_format)
                        )
                        is FirebaseAuthUserCollisionException -> showFieldError(
                            emailErrorText, getString(R.string.error_email_in_use)
                        )
                        else -> {
                            val message = exception?.localizedMessage ?: "Registration failed."
                            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
    }

    /**
     * Routes the user after authentication:
     *  - Returning user (initial setup already done) → Dashboard
     *  - New user (sign-up) → Onboarding (collect profile) → connect device
     *  - Login, first time → connect device (skip onboarding)
     */
    private fun navigateAfterAuth(isNewUser: Boolean) {
        val uid = auth.currentUser?.uid ?: ""
        val destination = when {
            // Already completed initial setup before → straight to dashboard
            AppPreferences.isInitialSetupDone(this, uid) -> {
                Intent(this, MainActivity::class.java)
            }
            isNewUser -> {
                // Sign-up: go through onboarding first
                Intent(this, OnboardingActivity::class.java)
            }
            else -> {
                // Login (first time on this device): skip onboarding, go to device connection
                AppPreferences.setOnboardingComplete(this, true)
                AppPreferences.setInitialSetupDone(this, uid, true)
                Intent(this, MainActivity::class.java).apply {
                    putExtra(MainActivity.EXTRA_NAVIGATE_TO_SCANNER, true)
                }
            }
        }
        startActivity(destination)
        finish()
    }

    override fun onStart() {
        super.onStart()
        if (auth.currentUser != null) {
            navigateAfterAuth(isNewUser = false)
        }
    }

    // ── UI helpers ───────────────────────────────────────────────────────

    private fun updateUi(
        actionButton: Button, toggleText: TextView,
        usernameLayout: TextInputLayout, confirmPasswordLayout: TextInputLayout
    ) {
        if (isLoginMode) {
            actionButton.text = getString(R.string.login)
            toggleText.text = getString(R.string.no_account_sign_up)
            usernameLayout.visibility = View.GONE
            confirmPasswordLayout.visibility = View.GONE
        } else {
            actionButton.text = getString(R.string.sign_up)
            toggleText.text = getString(R.string.have_account_log_in)
            usernameLayout.visibility = View.VISIBLE
            confirmPasswordLayout.visibility = View.VISIBLE
        }
    }

    private fun showFieldError(textView: TextView, message: String) {
        textView.text = message
        textView.visibility = View.VISIBLE
    }

    private fun clearAllErrors(vararg errorTexts: TextView) {
        errorTexts.forEach {
            it.text = ""
            it.visibility = View.GONE
        }
    }

    private fun showLoadingDialog(message: String) {
        dismissLoadingDialog()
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
}

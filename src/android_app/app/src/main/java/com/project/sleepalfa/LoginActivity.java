package com.project.sleepalfa;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public class LoginActivity extends AppCompatActivity {

    private static final String PREFS_NAME = "auth_prefs";
    private static final String KEY_EMAIL = "email";
    private static final String KEY_PASSWORD_HASH = "password_hash";
    private static final String KEY_LOGGED_IN = "logged_in";

    private SharedPreferences prefs;
    private boolean isLoginMode = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);

        if (prefs.getBoolean(KEY_LOGGED_IN, false)) {
            navigateToHome();
            return;
        }

        setContentView(R.layout.activity_login);

        EditText emailInput = findViewById(R.id.input_email);
        EditText passwordInput = findViewById(R.id.input_password);
        Button actionButton = findViewById(R.id.button_primary);
        TextView toggleText = findViewById(R.id.text_toggle_mode);

        updateUi(actionButton, toggleText);

        toggleText.setOnClickListener(view -> {
            isLoginMode = !isLoginMode;
            updateUi(actionButton, toggleText);
        });

        actionButton.setOnClickListener(view -> {
            String email = emailInput.getText().toString().trim();
            String password = passwordInput.getText().toString().trim();

            if (email.isEmpty() || password.isEmpty()) {
                showMessage(getString(R.string.error_empty_fields));
                return;
            }

            if (isLoginMode) {
                String savedEmail = prefs.getString(KEY_EMAIL, null);
                String savedHash = prefs.getString(KEY_PASSWORD_HASH, null);
                if (savedEmail == null || savedHash == null) {
                    showMessage(getString(R.string.error_no_account));
                    return;
                }

                if (email.equals(savedEmail) && hash(password).equals(savedHash)) {
                    prefs.edit().putBoolean(KEY_LOGGED_IN, true).apply();
                    navigateToHome();
                } else {
                    showMessage(getString(R.string.error_invalid_credentials));
                }
            } else {
                prefs.edit()
                        .putString(KEY_EMAIL, email)
                        .putString(KEY_PASSWORD_HASH, hash(password))
                        .putBoolean(KEY_LOGGED_IN, true)
                        .apply();
                navigateToHome();
            }
        });
    }

    private void updateUi(Button actionButton, TextView toggleText) {
        if (isLoginMode) {
            actionButton.setText(getString(R.string.login));
            toggleText.setText(getString(R.string.no_account_sign_up));
        } else {
            actionButton.setText(getString(R.string.sign_up));
            toggleText.setText(getString(R.string.have_account_log_in));
        }
    }

    private void navigateToHome() {
        startActivity(new Intent(this, HomeActivity.class));
        finish();
    }

    private void showMessage(String message) {
        TextView statusText = findViewById(R.id.text_status);
        statusText.setText(message);
    }

    private String hash(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(input.getBytes());
            StringBuilder builder = new StringBuilder();
            for (byte b : bytes) {
                builder.append(String.format("%02x", b));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}

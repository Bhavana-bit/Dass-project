package com.project.sleepalfa;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;

public class HomeActivity extends AppCompatActivity {

    private static final String PREFS_NAME = "auth_prefs";
    private static final String KEY_EMAIL = "email";
    private static final String KEY_LOGGED_IN = "logged_in";

    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);

        if (!prefs.getBoolean(KEY_LOGGED_IN, false)) {
            navigateToLogin();
            return;
        }

        setContentView(R.layout.activity_home);

        String email = prefs.getString(KEY_EMAIL, null);
        TextView welcomeText = findViewById(R.id.text_welcome);
        if (email == null || email.trim().isEmpty()) {
            welcomeText.setText(getString(R.string.welcome_user));
        } else {
            welcomeText.setText(getString(R.string.welcome_user_named, email));
        }

        Button logoutButton = findViewById(R.id.button_logout);
        logoutButton.setOnClickListener(view -> {
            prefs.edit().putBoolean(KEY_LOGGED_IN, false).apply();
            navigateToLogin();
        });
    }

    private void navigateToLogin() {
        startActivity(new Intent(this, LoginActivity.class));
        finish();
    }
}

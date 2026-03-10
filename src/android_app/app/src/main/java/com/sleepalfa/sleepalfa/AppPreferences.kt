package com.sleepalfa.sleepalfa

import android.content.Context

/**
 * Lightweight SharedPreferences helper for tracking app setup state.
 * Tracks whether the user has completed onboarding and initial device connection.
 */
object AppPreferences {

    private const val PREFS_NAME = "sleepalfa_prefs"
    private const val KEY_ONBOARDING_COMPLETE = "onboarding_complete"
    private const val KEY_DEVICE_SETUP_COMPLETE = "device_setup_complete"
    private const val KEY_INITIAL_SETUP_DONE = "initial_setup_done"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isOnboardingComplete(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ONBOARDING_COMPLETE, false)

    fun setOnboardingComplete(context: Context, complete: Boolean) {
        prefs(context).edit().putBoolean(KEY_ONBOARDING_COMPLETE, complete).apply()
    }

    fun isDeviceSetupComplete(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DEVICE_SETUP_COMPLETE, false)

    fun setDeviceSetupComplete(context: Context, complete: Boolean) {
        prefs(context).edit().putBoolean(KEY_DEVICE_SETUP_COMPLETE, complete).apply()
    }

    /** True after the given user has completed login/signup + initial setup flow at least once. */
    fun isInitialSetupDone(context: Context, uid: String): Boolean =
        prefs(context).getBoolean("${KEY_INITIAL_SETUP_DONE}_$uid", false)

    fun setInitialSetupDone(context: Context, uid: String, done: Boolean) {
        prefs(context).edit().putBoolean("${KEY_INITIAL_SETUP_DONE}_$uid", done).apply()
    }
}

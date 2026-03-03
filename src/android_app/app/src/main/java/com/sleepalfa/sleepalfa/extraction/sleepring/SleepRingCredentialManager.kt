package com.sleepalfa.sleepalfa.extraction.sleepring

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Securely persists the Yucheng API credentials (accessKey & accessSecret)
 * using [EncryptedSharedPreferences].
 *
 * Usage:
 * ```
 * val mgr = SleepRingCredentialManager(context)
 * mgr.saveCredentials("key", "secret")
 * val config = mgr.buildConfig()   // nullable — returns null when nothing stored
 * ```
 */
class SleepRingCredentialManager(context: Context) {

    private val prefs: SharedPreferences

    init {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        prefs = EncryptedSharedPreferences.create(
            context,
            PREFS_FILE,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    // ── Public API ──────────────────────────────────────────────

    /** Persist the Yucheng access credentials. */
    fun saveCredentials(accessKey: String, accessSecret: String) {
        prefs.edit {
            putString(KEY_ACCESS_KEY, accessKey)
            putString(KEY_ACCESS_SECRET, accessSecret)
        }
    }

    /** Returns `true` when both accessKey and accessSecret are present. */
    fun hasCredentials(): Boolean {
        return !prefs.getString(KEY_ACCESS_KEY, null).isNullOrBlank()
                && !prefs.getString(KEY_ACCESS_SECRET, null).isNullOrBlank()
    }

    /** Retrieve the stored accessKey, or null. */
    fun getAccessKey(): String? = prefs.getString(KEY_ACCESS_KEY, null)

    /** Retrieve the stored accessSecret, or null. */
    fun getAccessSecret(): String? = prefs.getString(KEY_ACCESS_SECRET, null)

    /** Build a [SleepRingConfig] from stored credentials, or null if missing. */
    fun buildConfig(): SleepRingConfig? {
        val key = getAccessKey()
        val secret = getAccessSecret()
        if (key.isNullOrBlank() || secret.isNullOrBlank()) return null
        return SleepRingConfig(accessKey = key, accessSecret = secret)
    }

    /** Remove all stored credentials. */
    fun clearCredentials() {
        prefs.edit {
            remove(KEY_ACCESS_KEY)
            remove(KEY_ACCESS_SECRET)
        }
    }

    companion object {
        private const val PREFS_FILE = "sleep_ring_credentials"
        private const val KEY_ACCESS_KEY = "yucheng_access_key"
        private const val KEY_ACCESS_SECRET = "yucheng_access_secret"
    }
}

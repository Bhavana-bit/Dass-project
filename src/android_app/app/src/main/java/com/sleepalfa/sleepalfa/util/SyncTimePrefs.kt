package com.sleepalfa.sleepalfa.util

import android.content.Context

/**
 * Tracks the timestamp of the last successful ring data sync,
 * persisted across app launches. Shared by HomeFragment and ProfileFragment
 * so both surfaces show the same "Last sync" value.
 */
object SyncTimePrefs {
    private const val PREFS = "sleepalfa_sync"
    private const val KEY_LAST_SYNC_MS = "last_sync_ms"

    fun setLastSyncNow(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_SYNC_MS, System.currentTimeMillis())
            .apply()
    }

    /** Returns last sync epoch ms, or 0 if never synced. */
    fun getLastSyncMs(context: Context): Long =
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_SYNC_MS, 0L)
}

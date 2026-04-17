package com.sleepalfa.sleepalfa

import android.app.Application
import android.util.Log
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.ktx.firestore
import com.google.firebase.ktx.Firebase
import com.sleepalfa.sleepalfa.data.CachedHealthRepository
import com.yucheng.ycbtsdk.YCBTClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Application class — initialises the YCBT SDK early, as required by the SDK
 * documentation ("Application中调用").
 */
class SleepAlfaApp : Application() {

    companion object {
        private const val TAG = "SleepAlfaApp"
    }

    override fun onCreate() {
        super.onCreate()
        try {
            YCBTClient.initClient(this, false, true)
            Log.d(TAG, "YCBT SDK initialised in Application.onCreate()")
        } catch (e: Exception) {
            Log.e(TAG, "YCBT SDK init failed: ${e.message}", e)
        }

        // Initialise Firebase App Check (Play Integrity attestation)
        try {
            val appCheck = FirebaseAppCheck.getInstance()
            appCheck.installAppCheckProviderFactory(
                PlayIntegrityAppCheckProviderFactory.getInstance()
            )
            Log.d(TAG, "Firebase App Check initialised (Play Integrity)")
        } catch (e: Exception) {
            Log.e(TAG, "App Check init failed: ${e.message}", e)
        }

        // Configure Firestore offline persistence (enabled by default, but set explicit cache size)
        try {
            val settings = FirebaseFirestoreSettings.Builder()
                .setPersistenceEnabled(true)
                .setCacheSizeBytes(50L * 1024 * 1024) // 50 MB — enough for last 10 syncs
                .build()
            Firebase.firestore.firestoreSettings = settings
            Log.d(TAG, "Firestore offline persistence configured (50 MB cache)")
        } catch (e: Exception) {
            Log.e(TAG, "Firestore settings configuration failed: ${e.message}", e)
        }

        // Initialise Room cache for health data
        CachedHealthRepository.init(this)
        CoroutineScope(Dispatchers.IO).launch {
            try {
                CachedHealthRepository.evictOldEntries()
            } catch (e: Exception) {
                Log.e(TAG, "Cache eviction failed: ${e.message}", e)
            }
        }
        Log.d(TAG, "Room health data cache initialised")
    }
}

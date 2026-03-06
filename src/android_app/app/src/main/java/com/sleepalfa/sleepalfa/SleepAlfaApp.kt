package com.sleepalfa.sleepalfa

import android.app.Application
import android.util.Log
import com.yucheng.ycbtsdk.YCBTClient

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
    }
}

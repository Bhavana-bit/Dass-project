package com.sleepalfa.sleepalfa.extraction.sleepring

import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Timestamped logger that writes to Logcat and, if set, a UI sink. */
internal class YcbtLogger(private val tag: String) {

    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    /** Called on the emitting thread for each line. */
    var sink: ((String) -> Unit)? = null

    fun log(message: String) {
        val line = "[${fmt.format(Date())}] $message"
        Log.d(tag, line)
        sink?.invoke(line)
    }
}

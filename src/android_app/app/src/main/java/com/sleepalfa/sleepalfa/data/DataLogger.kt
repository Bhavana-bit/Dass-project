package com.sleepalfa.sleepalfa.data

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DataLogger(private val context: Context) {
    private val logsDir = File(context.cacheDir, "ble_data_logs")
    private var currentLogFile: File? = null
    private val dateFormatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    init {
        if (!logsDir.exists()) {
            logsDir.mkdirs()
        }
    }

    fun startNewSession(deviceName: String, deviceMac: String): String {
        val timestamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        val cleanDeviceName = deviceName.replace("[^a-zA-Z0-9]".toRegex(), "_")
        val fileName = "${timestamp}_${cleanDeviceName}_${deviceMac}.log"
        currentLogFile = File(logsDir, fileName)

        logMessage("=== BLE Data Collection Session ===")
        logMessage("Device: $deviceName")
        logMessage("MAC Address: $deviceMac")
        logMessage("Started: ${Date()}")
        logMessage("")

        return currentLogFile?.absolutePath ?: ""
    }

    fun logMessage(message: String) {
        currentLogFile?.appendText("${dateFormatter.format(Date())} - $message\n")
    }

    fun logCharacteristicData(uuid: String, data: ByteArray) {
        val hexString = data.joinToString(" ") { "%02x".format(it) }
        val timestamp = dateFormatter.format(Date())
        currentLogFile?.appendText("$timestamp - CHAR:$uuid [${data.size}B] $hexString\n")
    }

    fun logSensorData(sensorType: String, values: List<Float>) {
        val timestamp = dateFormatter.format(Date())
        val valuesStr = values.joinToString(",")
        currentLogFile?.appendText("$timestamp - SENSOR:$sensorType $valuesStr\n")
    }

    fun logHeartRate(heartRate: Int, timestamp: Long? = null) {
        val ts = timestamp?.let { Date(it) } ?: Date()
        currentLogFile?.appendText("${dateFormatter.format(ts)} - HR:$heartRate bpm\n")
    }

    fun logEcgData(ecgSamples: List<Int>) {
        val timestamp = dateFormatter.format(Date())
        val samplesStr = ecgSamples.joinToString(",")
        currentLogFile?.appendText("$timestamp - ECG [${ecgSamples.size}] $samplesStr\n")
    }

    fun logError(error: String) {
        currentLogFile?.appendText("${dateFormatter.format(Date())} - ERROR: $error\n")
    }

    fun endSession() {
        logMessage("Session ended: ${Date()}")
        logMessage("")
    }

    fun getLogFilePath(): String? = currentLogFile?.absolutePath

    fun getAllLogFiles(): List<File> = logsDir.listFiles()?.toList() ?: emptyList()

    fun clearOldLogs(daysOld: Int = 7) {
        val cutoffTime = System.currentTimeMillis() - (daysOld * 24 * 60 * 60 * 1000)
        logsDir.listFiles()?.forEach { file ->
            if (file.lastModified() < cutoffTime) {
                file.delete()
            }
        }
    }
}

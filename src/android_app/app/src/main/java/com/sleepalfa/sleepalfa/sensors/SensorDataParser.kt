package com.sleepalfa.sleepalfa.sensors

import android.util.Log

class SensorDataParser {
    companion object {
        private const val TAG = "SensorDataParser"

        fun parseHeartRateData(data: ByteArray): Int? {
            return if (data.isNotEmpty()) {
                data[0].toInt() and 0xFF
            } else null
        }

        fun parseAccelerometerData(data: ByteArray): FloatArray? {
            return if (data.size >= 6) {
                val x = bytesToShort(data[0], data[1]).toFloat() / 1000f
                val y = bytesToShort(data[2], data[3]).toFloat() / 1000f
                val z = bytesToShort(data[4], data[5]).toFloat() / 1000f
                floatArrayOf(x, y, z)
            } else null
        }

        fun parseGyroscopeData(data: ByteArray): FloatArray? {
            return if (data.size >= 6) {
                val x = bytesToShort(data[0], data[1]).toFloat() / 100f
                val y = bytesToShort(data[2], data[3]).toFloat() / 100f
                val z = bytesToShort(data[4], data[5]).toFloat() / 100f
                floatArrayOf(x, y, z)
            } else null
        }

        fun parseTemperatureData(data: ByteArray): Float? {
            return if (data.size >= 2) {
                bytesToShort(data[0], data[1]).toFloat() / 100f
            } else null
        }

        fun parseEcgData(data: ByteArray): List<Int> {
            val samples = mutableListOf<Int>()
            for (i in data.indices step 2) {
                if (i + 1 < data.size) {
                    val sample = bytesToShort(data[i], data[i + 1]).toInt()
                    samples.add(sample)
                }
            }
            return samples
        }

        fun parseSpO2Data(data: ByteArray): Int? {
            return if (data.isNotEmpty()) {
                (data[0].toInt() and 0xFF)
            } else null
        }

        fun parseStressData(data: ByteArray): Int? {
            return if (data.isNotEmpty()) {
                (data[0].toInt() and 0xFF)
            } else null
        }

        fun parseRespirationRateData(data: ByteArray): Float? {
            return if (data.size >= 2) {
                bytesToShort(data[0], data[1]).toFloat() / 10f
            } else null
        }

        private fun bytesToShort(b1: Byte, b2: Byte): Short {
            return ((b2.toInt() and 0xFF) shl 8 or (b1.toInt() and 0xFF)).toShort()
        }
    }
}

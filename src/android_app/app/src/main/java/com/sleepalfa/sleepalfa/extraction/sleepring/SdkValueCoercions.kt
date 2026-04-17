package com.sleepalfa.sleepalfa.extraction.sleepring

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/** Stateless coercions for the loosely-typed values returned by the YCBT SDK. */
internal object SdkValueCoercions {

    private val ISO_FMT = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }

    fun toInt(value: Any?): Int? = when (value) {
        is Int -> value
        is Number -> value.toInt()
        is String -> value.toIntOrNull()
        else -> null
    }

    fun toLong(value: Any?): Long? = when (value) {
        is Long -> value
        is Number -> value.toLong()
        is String -> value.toLongOrNull()
        else -> null
    }

    /** Combine SDK integer + tenths fields into a decimal (36, 5 → 36.5). */
    fun combineIntFloat(intPart: Int, floatPart: Int): Double {
        if (intPart == 0 && floatPart == 0) return 0.0
        return intPart + floatPart / 10.0
    }

    /** Format an epoch (seconds or millis) as UTC ISO-8601. */
    fun formatTimestamp(epoch: Long): String {
        val millis = if (epoch > 1_000_000_000_000L) epoch else epoch * 1000
        return ISO_FMT.format(Date(millis))
    }

    fun generateId(): String = UUID.randomUUID().toString().take(12)

    /** Normalise a `data` field that may be a single map or a list of maps. */
    fun flattenDataList(raw: Any?): List<Map<*, *>> = when (raw) {
        null -> emptyList()
        is List<*> -> raw.filterIsInstance<Map<*, *>>()
        is Map<*, *> -> listOf(raw)
        else -> emptyList()
    }
}

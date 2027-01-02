package com.shuaib.classmate.utils

import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Pure stateless date/time helpers extracted from ClassMateAcademicScreensSupabase.
 * Uses a single cached [DateTimeFormatter] to avoid allocations inside RecyclerView binds.
 */
object AcademicDateTimeUtils {

    private val HOUR_12_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("hh:mm a", Locale.ENGLISH)

    fun parseLocalTime(value: String?): LocalTime? {
        if (value.isNullOrBlank()) return null
        return runCatching {
            val trimmed = value.trim()
            val parts = trimmed.split(":")
            if (parts.size >= 2) {
                val h = parts[0].toIntOrNull() ?: return null
                val m = parts[1].take(2).toIntOrNull() ?: return null
                LocalTime.of(h.coerceIn(0, 23), m.coerceIn(0, 59))
            } else {
                LocalTime.parse(trimmed.take(8))
            }
        }.getOrNull()
    }

    fun formatHour12(value: String): String =
        parseLocalTime(value)?.format(HOUR_12_FORMATTER) ?: value.take(5)
}

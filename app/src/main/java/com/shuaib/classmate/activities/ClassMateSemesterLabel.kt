package com.shuaib.classmate.activities

/**
 * Converts a 1-based semester number (1..8) into university Year/Semester labels.
 * e.g. 1 -> "1st Year · 1st Semester", 3 -> "2nd Year · 1st Semester", 8 -> "4th Year · 2nd Semester".
 */
object ClassMateSemesterLabel {

    private fun ordinal(n: Int): String = when (n) {
        1 -> "1st"
        2 -> "2nd"
        3 -> "3rd"
        else -> "${n}th"
    }

    fun yearNumber(semesterNumber: Int): Int = ((semesterNumber.coerceAtLeast(1) - 1) / 2) + 1

    fun termNumber(semesterNumber: Int): Int = if (semesterNumber.coerceAtLeast(1) % 2 == 1) 1 else 2

    fun yearLabel(semesterNumber: Int): String = "${ordinal(yearNumber(semesterNumber))} Year"

    fun termLabel(semesterNumber: Int): String = "${ordinal(termNumber(semesterNumber))} Semester"

    fun termShort(semesterNumber: Int): String = "${ordinal(termNumber(semesterNumber))} Sem"

    /** Full human-readable label: "2nd Year · 1st Semester". */
    fun format(semesterNumber: Int): String {
        if (semesterNumber <= 0) return "No Semester"
        return "${yearLabel(semesterNumber)} · ${termLabel(semesterNumber)}"
    }

    /** Compact label for KPI cards and badges: "2Y · 1S". */
    fun compact(semesterNumber: Int): String {
        if (semesterNumber <= 0) return "None"
        return "${yearNumber(semesterNumber)}Y · ${termNumber(semesterNumber)}S"
    }

    /** Medium label for subtitles: "2nd Yr · 1st Sem". */
    fun medium(semesterNumber: Int): String {
        if (semesterNumber <= 0) return "No Semester"
        return "${ordinal(yearNumber(semesterNumber))} Yr · ${termShort(semesterNumber)}"
    }
}

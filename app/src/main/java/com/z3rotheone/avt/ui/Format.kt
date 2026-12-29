package com.z3rotheone.avt.ui

import java.util.Locale
import kotlin.math.roundToLong

/** 83.42 -> "1:23.4"; with [tenths] off, "1:23". */
fun clock(sec: Double, tenths: Boolean = true): String {
    val t = if (tenths) (sec * 10).roundToLong() else (sec.roundToLong() * 10)
    val h = t / 36_000
    val m = t / 600 % 60
    val s = t / 10 % 60
    val base = if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
    return if (tenths) "$base.${t % 10}" else base
}

/** With hundredths, for lining up a cut: 83.42 -> "1:23.42". */
fun fineClock(sec: Double): String {
    val t = (sec * 100).roundToLong()
    return "${clock((t / 100).toDouble(), false)}.${String.format(Locale.US, "%02d", t % 100)}"
}

/** Reads "83.4", "1:23.4" or "1:02:03". Null if it isn't a time. */
fun parseClock(text: String): Double? {
    val parts = text.trim().replace(',', '.').split(':')
    if (parts.size > 3 || parts.any { it.isBlank() }) return null
    var total = 0.0
    for (p in parts) {
        val v = p.toDoubleOrNull() ?: return null
        if (v < 0 || !v.isFinite()) return null
        total = total * 60 + v
    }
    return total
}

fun fileSize(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> String.format(Locale.US, "%.1f GB", bytes / 1e9)
    bytes >= 1_000_000 -> String.format(Locale.US, "%.1f MB", bytes / 1e6)
    else -> "${(bytes / 1000).coerceAtLeast(1)} KB"
}

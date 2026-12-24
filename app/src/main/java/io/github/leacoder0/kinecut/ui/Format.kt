package io.github.leacoder0.kinecut.ui

import java.util.Locale

fun formatMs(ms: Long): String {
    val totalTenths = ms / 100
    val tenths = totalTenths % 10
    val s = totalTenths / 10
    return String.format(Locale.US, "%02d:%02d.%d", s / 60, s % 60, tenths)
}

/** Short human duration: "0.4s", "12s", "1:07". */
fun formatDuration(ms: Long): String = when {
    ms < 10_000 -> String.format(Locale.US, "%.1fs", ms / 1000f)
    ms < 60_000 -> "${ms / 1000}s"
    else -> String.format(Locale.US, "%d:%02d", ms / 60_000, ms / 1000 % 60)
}

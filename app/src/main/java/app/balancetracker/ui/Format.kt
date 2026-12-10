package app.balancetracker.ui

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private val dateTimeFmt = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
private val dateFmt = DateTimeFormatter.ofPattern("dd/MM/yyyy")

/** 1234567 → "1.234.567 ₫" (Vietnamese grouping). */
fun formatVnd(value: Long): String {
    val grouped = "%,d".format(Locale.US, abs(value)).replace(',', '.')
    return (if (value < 0) "-" else "") + grouped + " ₫"
}

fun formatDateTime(epochMillis: Long): String =
    dateTimeFmt.format(Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()))

fun formatEpochDay(epochDay: Long): String = dateFmt.format(LocalDate.ofEpochDay(epochDay))

/** Keeps digits only: "1.000.000" → 1000000. */
fun parseAmount(input: String): Long? = input.filter(Char::isDigit).takeIf { it.isNotEmpty() }?.toLongOrNull()

/** Short form for small spaces (calendar cells): 45000 → "45k", 1500000 → "1.5M". */
fun formatCompact(value: Long): String {
    val a = abs(value)
    fun trim(x: Double) = (if (x >= 100) "%.0f" else "%.1f").format(Locale.US, x).removeSuffix(".0")
    val body = when {
        a >= 1_000_000 -> trim(a / 1_000_000.0) + "M"
        a >= 1_000 -> trim(a / 1_000.0) + "k"
        else -> a.toString()
    }
    return (if (value < 0) "-" else "") + body
}

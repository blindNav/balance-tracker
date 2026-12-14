package app.balancetracker.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class FormatTest {
    @Test
    fun vnd_grouping() {
        assertEquals("1.234.567 ₫", formatVnd(1_234_567))
        assertEquals("-50.000 ₫", formatVnd(-50_000))
        assertEquals("0 ₫", formatVnd(0))
    }

    @Test
    fun compact() {
        assertEquals("950", formatCompact(950))
        assertEquals("45k", formatCompact(45_000))
        assertEquals("1.5k", formatCompact(1_500))
        assertEquals("120k", formatCompact(120_000))
        assertEquals("1.2M", formatCompact(1_234_567))
        assertEquals("10M", formatCompact(10_000_000))
        assertEquals("-2.5M", formatCompact(-2_500_000))
    }

    @Test
    fun parse_amount_keeps_digits() {
        assertEquals(1_000_000L, parseAmount("1.000.000"))
        assertEquals(null, parseAmount("abc"))
    }

    @Test
    fun dates_are_day_month_year() {
        assertEquals("05/01/2026", formatDate(LocalDate.of(2026, 1, 5)))
        assertEquals("14/12/2026", formatEpochDay(LocalDate.of(2026, 12, 14).toEpochDay()))
    }
}

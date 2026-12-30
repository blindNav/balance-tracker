package app.balancetracker.data

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class BalanceStartTest {

    /** Stats screens follow this key: a backup or update-check timestamp must not make them reload. */
    @Test
    fun only_initial_balance_and_date_changes_emit() = runTest {
        val a = AppSettings(initialBalance = 1, initialBalanceEpochDay = 20_000)
        val out = flowOf(
            a,
            a.copy(lastBackupMillis = 5),
            a.copy(lastUpdateCheckMillis = 6),
            a.copy(reminderMinutes = 1),
            a.copy(initialBalance = 2),
            a.copy(initialBalance = 2, initialBalanceEpochDay = 20_001),
        ).balanceStart().toList()
        assertEquals(listOf(BalanceStart(1, 20_000), BalanceStart(2, 20_000), BalanceStart(2, 20_001)), out)
    }

    /** Tracking from December 10: December counts from the 10th, January as a whole. */
    @Test
    fun a_period_counts_from_the_later_of_its_start_and_the_start_date() {
        val zone = java.time.ZoneOffset.UTC
        fun ms(date: String) = java.time.LocalDate.parse(date).startMillis(zone)
        val start = BalanceStart(0, java.time.LocalDate.parse("2026-12-10").toEpochDay())
        assertEquals(ms("2026-12-10"), start.countedFrom(ms("2026-12-01"), zone))
        assertEquals(ms("2027-01-01"), start.countedFrom(ms("2027-01-01"), zone))
        assertEquals(ms("2026-12-10"), start.countedFrom(Long.MIN_VALUE, zone))
        assertEquals(ms("2026-12-01"), start.copy(initialBalance = null).countedFrom(ms("2026-12-01"), zone))
    }
}

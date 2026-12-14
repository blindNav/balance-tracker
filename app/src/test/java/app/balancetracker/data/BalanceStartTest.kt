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
}

package app.balancetracker.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.ZoneId

/**
 * The only settings the balance maths depends on. Screens that compute balances follow this
 * instead of all settings, so a backup or update-check timestamp does not make them reload.
 */
data class BalanceStart(val initialBalance: Long?, val epochDay: Long) {
    /** Transactions before this day are not counted. */
    val startDate: LocalDate get() = LocalDate.ofEpochDay(epochDay)

    fun startMillis(zone: ZoneId): Long = startDate.startMillis(zone)

    /**
     * Where the counted rows of a period that begins at [periodStartMillis] start: not before the
     * tracking start. Without an initial balance nothing is tracked from a date yet: the whole period.
     */
    fun countedFrom(periodStartMillis: Long, zone: ZoneId): Long =
        if (initialBalance == null) periodStartMillis else maxOf(periodStartMillis, startMillis(zone))
}

fun Flow<AppSettings>.balanceStart(): Flow<BalanceStart> =
    map { BalanceStart(it.initialBalance, it.initialBalanceEpochDay) }.distinctUntilChanged()

package app.balancetracker.data.recurring

import app.balancetracker.data.db.Recurring
import app.balancetracker.data.db.Txn
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

fun YearMonth.monthIndex(): Int = year * 12 + (monthValue - 1)

fun monthOf(index: Int): YearMonth = YearMonth.of(Math.floorDiv(index, 12), Math.floorMod(index, 12) + 1)

/**
 * First months a repeating entry may have (as [monthIndex] values): the date picker, the form and the
 * backup file use the same range, so every rule that can be saved can also be restored.
 */
val RECURRING_START_MONTHS: IntRange = YearMonth.of(1900, 1).monthIndex()..YearMonth.of(2100, 12).monthIndex()

/** Date of [r] in [month] (day 31 → last day of shorter months). */
fun occurrenceDate(r: Recurring, month: YearMonth): LocalDate =
    month.atDay(minOf(r.dayOfMonth, month.lengthOfMonth()))

/** What a repeating entry still has to add, up to and including [today]. */
data class DueResult(val transactions: List<Txn>, val lastAddedMonth: Int?)

object RecurringPlanner {
    /** Added transactions get this time of day. */
    val TIME: LocalTime = LocalTime.of(8, 0)

    fun due(r: Recurring, today: LocalDate, zone: ZoneId): DueResult {
        if (!r.active) return DueResult(emptyList(), r.lastAddedMonth)
        val first = maxOf(r.startMonth, (r.lastAddedMonth ?: Int.MIN_VALUE / 2) + 1)
        val last = YearMonth.from(today).monthIndex()
        val out = mutableListOf<Txn>()
        var lastAdded = r.lastAddedMonth
        for (m in first..last) {
            val date = occurrenceDate(r, monthOf(m))
            if (date.isAfter(today)) break
            out += Txn(
                amount = r.amount,
                type = r.type,
                timestamp = date.atTime(TIME).atZone(zone).toInstant().toEpochMilli(),
                categoryId = r.categoryId,
                note = r.note,
                accountId = r.accountId,
            )
            lastAdded = m
        }
        return DueResult(out, lastAdded)
    }

    /** Next date this entry will add a transaction, or null when paused. */
    fun nextDate(r: Recurring, today: LocalDate): LocalDate? {
        if (!r.active) return null
        var m = maxOf(r.startMonth, (r.lastAddedMonth ?: Int.MIN_VALUE / 2) + 1)
        while (true) {
            val d = occurrenceDate(r, monthOf(m))
            if (!d.isBefore(today) || m > YearMonth.from(today).monthIndex()) return d
            m++
        }
    }
}

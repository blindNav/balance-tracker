package app.balancetracker.data.stats

import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.ZoneId

/**
 * The calculator as it was up to v0.5.1 (every row since the start, filtered in memory), kept
 * unchanged as the reference for [BalanceCalculatorEquivalenceTest].
 */
internal class LegacyBalanceCalculator(
    private val initialBalance: Long,
    private val startDate: LocalDate,
    private val zone: ZoneId,
) {
    private val startMonth: YearMonth = YearMonth.from(startDate)

    private fun Txn.date(): LocalDate = Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate()

    private fun Txn.signed(): Long = if (type == TxType.INCOME) amount else -amount

    private fun counted(all: List<Txn>): List<Pair<LocalDate, Txn>> =
        all.asSequence()
            .filterNot { it.excluded }
            .map { it.date() to it }
            .filter { (d, _) -> !d.isBefore(startDate) }
            .sortedWith(compareBy({ it.first }, { it.second.timestamp }, { it.second.id }))
            .toList()

    /** null when [month] is before the starting month. */
    fun month(month: YearMonth, all: List<Txn>): MonthSummary? = monthOf(month, counted(all))

    /** null when [date] is before the starting date. */
    fun day(date: LocalDate, all: List<Txn>): DaySummary? {
        if (date.isBefore(startDate)) return null
        val rows = counted(all)
        val opening = initialBalance + rows.filter { (d, _) -> d.isBefore(date) }.sumOf { it.second.signed() }
        val today = rows.filter { (d, _) -> d == date }.map { it.second }
        return DaySummary(
            date = date,
            opening = opening,
            income = today.filter { it.type == TxType.INCOME }.sumOf { it.amount },
            spending = today.filter { it.type == TxType.EXPENSE }.sumOf { it.amount },
            incomeByCategory = totalsByCategory(today, TxType.INCOME),
            spendingByCategory = totalsByCategory(today, TxType.EXPENSE),
            transactions = today,
        )
    }

    fun year(year: Int, all: List<Txn>): YearSummary {
        val rows = counted(all)
        val months = Month.entries.map { m -> monthOf(YearMonth.of(year, m), rows) }
        val tracked = months.filterNotNull()
        return YearSummary(
            year = year,
            months = months,
            incomeByCategory = mergeTotals(tracked.map { it.incomeByCategory }),
            spendingByCategory = mergeTotals(tracked.map { it.spendingByCategory }),
        )
    }

    private fun monthOf(month: YearMonth, rows: List<Pair<LocalDate, Txn>>): MonthSummary? {
        if (month.isBefore(startMonth)) return null
        val first = month.atDay(1)
        val opening = initialBalance + rows.filter { (d, _) -> d.isBefore(first) }.sumOf { it.second.signed() }
        val inMonth = rows.filter { (d, _) -> YearMonth.from(d) == month }.map { it.second }

        var running = opening
        val days = inMonth.groupBy { it.date() }.toSortedMap().map { (date, txns) ->
            val income = txns.filter { it.type == TxType.INCOME }.sumOf { it.amount }
            val spending = txns.filter { it.type == TxType.EXPENSE }.sumOf { it.amount }
            running += income - spending
            DayRow(date, income, spending, running, txns)
        }

        return MonthSummary(
            month = month,
            opening = opening,
            income = inMonth.filter { it.type == TxType.INCOME }.sumOf { it.amount },
            spending = inMonth.filter { it.type == TxType.EXPENSE }.sumOf { it.amount },
            incomeByCategory = totalsByCategory(inMonth, TxType.INCOME),
            spendingByCategory = totalsByCategory(inMonth, TxType.EXPENSE),
            days = days,
        )
    }

    private fun totalsByCategory(txns: List<Txn>, type: TxType): Map<Long?, Long> =
        txns.filter { it.type == type }
            .groupBy { it.categoryId }
            .mapValues { (_, list) -> list.sumOf { it.amount } }

    private fun mergeTotals(maps: List<Map<Long?, Long>>): Map<Long?, Long> =
        buildMap { maps.forEach { m -> m.forEach { (k, v) -> merge(k, v, Long::plus) } } }
}

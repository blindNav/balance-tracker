package app.balancetracker.data.stats

import app.balancetracker.data.db.Txn
import app.balancetracker.data.db.signedAmount
import java.time.LocalDate
import java.time.YearMonth

/** What StatsRepository would read for [r] from a database holding these rows (same SQL conditions). */
fun List<Txn>.periodData(r: StatsRange): PeriodData = PeriodData(
    netBefore = filter { !it.excluded && it.timestamp >= r.startMillis && it.timestamp < r.fromMillis }.sumOf { it.signedAmount },
    rows = filter { it.timestamp >= r.fromMillis && it.timestamp < r.toMillis }.sortedWith(compareBy({ it.timestamp }, { it.id })),
)

/** Test shorthands: compute from a whole list of rows, as the old API did. */
fun BalanceCalculator.day(date: LocalDate, all: List<Txn>): DaySummary? = day(date, all.periodData(dayRange(date)))

fun BalanceCalculator.month(month: YearMonth, all: List<Txn>): MonthSummary? = month(month, all.periodData(monthRange(month)))

fun BalanceCalculator.year(year: Int, all: List<Txn>): YearSummary = year(year, all.periodData(yearRange(year)))

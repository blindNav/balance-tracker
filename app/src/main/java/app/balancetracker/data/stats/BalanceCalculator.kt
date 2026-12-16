package app.balancetracker.data.stats

import app.balancetracker.data.BalanceStart
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import app.balancetracker.data.db.signedAmount
import app.balancetracker.data.startMillis
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** One day of a month sheet (Excel rows 9–39). */
data class DayRow(
    val date: LocalDate,
    val income: Long,
    val spending: Long,
    /** Balance at the end of this day (Excel column V), lent / debt entries included. */
    val balance: Long,
    val transactions: List<Txn>,
    /** Balance change from lent / debt entries (not income or spending). */
    val loanNet: Long = 0,
)

/** One month sheet header (Excel row 4) + category totals (row 40) + daily rows. */
data class MonthSummary(
    val month: YearMonth,
    /** Excel D4: initial balance for the first month, else previous month's closing. */
    val opening: Long,
    val income: Long,
    val spending: Long,
    /** categoryId (null = no category) → total. */
    val incomeByCategory: Map<Long?, Long>,
    val spendingByCategory: Map<Long?, Long>,
    val days: List<DayRow>,
    /** Balance change from lent / debt entries (not income or spending). */
    val loanNet: Long = 0,
) {
    /** Excel M4. */
    val net: Long get() = income - spending

    /** Excel P4 (+ lent / debt entries). */
    val closing: Long get() = opening + net + loanNet
}

/** One day in detail: balance before / after, totals, by category. */
data class DaySummary(
    val date: LocalDate,
    /** Balance at the start of the day. */
    val opening: Long,
    val income: Long,
    val spending: Long,
    val incomeByCategory: Map<Long?, Long>,
    val spendingByCategory: Map<Long?, Long>,
    /** Counted transactions of the day, in time order. */
    val transactions: List<Txn>,
    /** Balance change from lent / debt entries (not income or spending). */
    val loanNet: Long = 0,
) {
    val net: Long get() = income - spending
    val closing: Long get() = opening + net + loanNet
}

/** Summary sheet: 12 months + annual totals + spending by category. */
data class YearSummary(
    val year: Int,
    /** Index 0 = January. null = month is before the initial-balance date (not tracked). */
    val months: List<MonthSummary?>,
    val incomeByCategory: Map<Long?, Long>,
    val spendingByCategory: Map<Long?, Long>,
) {
    private val tracked: List<MonthSummary> = months.filterNotNull()
    val opening: Long? get() = tracked.firstOrNull()?.opening
    val income: Long = tracked.sumOf { it.income }
    val spending: Long = tracked.sumOf { it.spending }
    val loanNet: Long = tracked.sumOf { it.loanNet }
    val net: Long get() = income - spending

    /** Excel: annual closing = December closing. */
    val closing: Long? get() = tracked.lastOrNull()?.closing
}

/**
 * Where the rows of one period are and what comes before it, as epoch millis: the period's rows
 * are in [fromMillis, toMillis); its opening balance needs the net of [startMillis, fromMillis).
 * Not clamped to the start date (an empty range simply sums to 0).
 */
data class StatsRange(val startMillis: Long, val fromMillis: Long, val toMillis: Long)

/**
 * Input for one period: [netBefore] = balance change (income − spending, lent / debt entries included) of counted rows in
 * [StatsRange.startMillis, StatsRange.fromMillis); [rows] = every row of the period, ordered by
 * timestamp then id. Rows may include own transfers and days before the start date: the
 * calculator leaves those out.
 */
data class PeriodData(val netBefore: Long, val rows: List<Txn>)

/** null when no initial balance is set. */
fun BalanceStart.calculator(zone: ZoneId): BalanceCalculator? =
    initialBalance?.let { BalanceCalculator(it, startDate, zone) }

/**
 * Same calculation as Personal_Balance_Tracker.xlsx, with the app's rules:
 * - Starts from [initialBalance] on [startDate]; earlier transactions are ignored.
 * - Excluded transactions (own-account transfers) are ignored everywhere.
 * - Lent / debt entries move the balance but are not income or spending ([MonthSummary.loanNet]).
 * - Opening balance chains month to month and across years.
 * - The Excel "Gas" column bug (day-2 spending counted twice) is not copied.
 *
 * Works on one period at a time ([PeriodData] from StatsRepository): the opening balance comes
 * from an SQL sum, so the cost is one pass over the period's rows, not over all history.
 */
class BalanceCalculator(
    private val initialBalance: Long,
    private val startDate: LocalDate,
    private val zone: ZoneId,
) {
    private val startMonth: YearMonth = YearMonth.from(startDate)

    fun dayRange(date: LocalDate): StatsRange = range(date, date.plusDays(1))

    fun monthRange(month: YearMonth): StatsRange = range(month.atDay(1), month.plusMonths(1).atDay(1))

    fun yearRange(year: Int): StatsRange = range(LocalDate.of(year, 1, 1), LocalDate.of(year + 1, 1, 1))

    private fun range(first: LocalDate, end: LocalDate) =
        StatsRange(startDate.startMillis(zone), first.startMillis(zone), end.startMillis(zone))

    /** Local date of a counted row; null = own transfer or before the starting date. */
    private fun countedDate(t: Txn): LocalDate? {
        if (t.excluded) return null
        val d = Instant.ofEpochMilli(t.timestamp).atZone(zone).toLocalDate()
        return if (d.isBefore(startDate)) null else d
    }

    /** null when [date] is before the starting date. */
    fun day(date: LocalDate, data: PeriodData): DaySummary? {
        if (date.isBefore(startDate)) return null
        val totals = Totals()
        val txns = ArrayList<Txn>()
        for (t in data.rows) {
            if (countedDate(t) != date) continue
            txns += t
            totals.add(t)
        }
        return DaySummary(
            date, initialBalance + data.netBefore, totals.income, totals.spending,
            totals.incomeByCategory, totals.spendingByCategory, txns, totals.loanNet,
        )
    }

    /** null when [month] is before the starting month. */
    fun month(month: YearMonth, data: PeriodData): MonthSummary? {
        if (month.isBefore(startMonth)) return null
        val b = Buckets(1)
        for (t in data.rows) {
            val d = countedDate(t) ?: continue
            if (d.year == month.year && d.month == month.month) b.add(0, d, t)
        }
        return b.month(0, month, initialBalance + data.netBefore)
    }

    fun year(year: Int, data: PeriodData): YearSummary {
        val b = Buckets(12)
        val totals = Totals()
        for (t in data.rows) {
            val d = countedDate(t) ?: continue
            if (d.year != year) continue
            b.add(d.monthValue - 1, d, t)
            totals.add(t)
        }
        var opening = initialBalance + data.netBefore // chains month to month
        val months = List(12) { i ->
            val ym = YearMonth.of(year, i + 1)
            if (ym.isBefore(startMonth)) null else b.month(i, ym, opening).also { opening = it.closing }
        }
        return YearSummary(year, months, totals.incomeByCategory, totals.spendingByCategory)
    }

    /** Income / spending, lent / debt and per-category totals; categories keep the order rows first used them. */
    private class Totals {
        var income = 0L
        var spending = 0L
        var loanNet = 0L
        val incomeByCategory = LinkedHashMap<Long?, Long>()
        val spendingByCategory = LinkedHashMap<Long?, Long>()

        fun add(t: Txn) {
            if (t.loan != null) {
                loanNet += t.signedAmount
            } else if (t.type == TxType.INCOME) {
                income += t.amount
                incomeByCategory.merge(t.categoryId, t.amount, Long::plus)
            } else {
                spending += t.amount
                spendingByCategory.merge(t.categoryId, t.amount, Long::plus)
            }
        }
    }

    private class DayAcc(val date: LocalDate) {
        val totals = Totals()
        val txns = ArrayList<Txn>()
    }

    /** [months] × 31 day slots plus per-month totals, filled in row order. */
    private class Buckets(months: Int) {
        private val days = arrayOfNulls<DayAcc>(months * 31)
        private val monthTotals = Array(months) { Totals() }

        fun add(m: Int, d: LocalDate, t: Txn) {
            val i = m * 31 + d.dayOfMonth - 1
            val acc = days[i] ?: DayAcc(d).also { days[i] = it }
            acc.txns += t
            acc.totals.add(t)
            monthTotals[m].add(t)
        }

        fun month(m: Int, ym: YearMonth, opening: Long): MonthSummary {
            var running = opening
            val rows = ArrayList<DayRow>()
            for (i in m * 31 until m * 31 + 31) {
                val a = days[i] ?: continue
                running += a.totals.income - a.totals.spending + a.totals.loanNet
                rows += DayRow(a.date, a.totals.income, a.totals.spending, running, a.txns, a.totals.loanNet)
            }
            val t = monthTotals[m]
            return MonthSummary(ym, opening, t.income, t.spending, t.incomeByCategory, t.spendingByCategory, rows, t.loanNet)
        }
    }
}

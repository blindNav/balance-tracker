package app.balancetracker.data.stats

import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import app.balancetracker.data.startMillis
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Random

/**
 * The per-period calculator (SQL opening sum + the period's rows) must give exactly what the old
 * whole-history calculator gave, including the order of categories (it decides how ties are listed).
 */
class BalanceCalculatorEquivalenceTest {

    /** Zones with DST, a skipped day (Apia 2011-12-30), DST changes at midnight (São Paulo 2017–2018). */
    private val cases = listOf(
        "UTC" to 2026,
        "Asia/Ho_Chi_Minh" to 2026,
        "Europe/Berlin" to 2025,
        "America/New_York" to 2024,
        "Australia/Lord_Howe" to 2025,
        "America/Sao_Paulo" to 2017,
        "Pacific/Apia" to 2011,
    )

    @Test
    fun same_results_as_the_whole_history_calculator() {
        for ((zoneId, year) in cases) {
            val zone = ZoneId.of(zoneId)
            for (seed in 1..12) check(zone, year, Random(seed * 31L + year))
        }
    }

    private fun check(zone: ZoneId, year: Int, rnd: Random) {
        val spanStart = LocalDate.of(year, 1, 1)
        val spanEnd = LocalDate.of(year + 1, 12, 31)
        val startDate = spanStart.plusDays(rnd.nextInt(400).toLong())
        val initial = rnd.nextInt(5_000_000).toLong()
        val all = transactions(zone, spanStart, spanEnd, startDate, rnd)

        val legacy = LegacyBalanceCalculator(initial, startDate, zone)
        val calc = BalanceCalculator(initial, startDate, zone)
        val label = "$zone start=$startDate"

        var d = spanStart.minusDays(3)
        while (!d.isAfter(spanEnd.plusDays(3))) {
            val expected = legacy.day(d, all)
            val actual = calc.day(d, all.periodData(calc.dayRange(d)))
            assertEquals("$label day $d", expected, actual)
            assertSameOrder("$label day $d", expected?.incomeByCategory, actual?.incomeByCategory)
            assertSameOrder("$label day $d", expected?.spendingByCategory, actual?.spendingByCategory)
            d = d.plusDays(1)
        }
        var m = YearMonth.from(spanStart).minusMonths(1)
        while (!m.isAfter(YearMonth.from(spanEnd).plusMonths(1))) {
            val expected = legacy.month(m, all)
            val actual = calc.month(m, all.periodData(calc.monthRange(m)))
            assertEquals("$label month $m", expected, actual)
            assertSameOrder("$label month $m", expected?.incomeByCategory, actual?.incomeByCategory)
            assertSameOrder("$label month $m", expected?.spendingByCategory, actual?.spendingByCategory)
            m = m.plusMonths(1)
        }
        for (y in year - 1..year + 2) {
            val expected = legacy.year(y, all)
            val actual = calc.year(y, all.periodData(calc.yearRange(y)))
            assertEquals("$label year $y", expected, actual)
            assertEquals("$label year $y totals", listOf(expected.opening, expected.income, expected.spending, expected.closing),
                listOf(actual.opening, actual.income, actual.spending, actual.closing))
            assertSameOrder("$label year $y", expected.incomeByCategory, actual.incomeByCategory)
            assertSameOrder("$label year $y", expected.spendingByCategory, actual.spendingByCategory)
        }
    }

    private fun assertSameOrder(label: String, expected: Map<Long?, Long>?, actual: Map<Long?, Long>?) =
        assertEquals("$label category order", expected?.entries?.toList(), actual?.entries?.toList())

    /** Random rows around the span, plus rows exactly on and 1 ms before every boundary, and equal timestamps. */
    private fun transactions(zone: ZoneId, spanStart: LocalDate, spanEnd: LocalDate, startDate: LocalDate, rnd: Random): List<Txn> {
        val from = spanStart.minusDays(60).startMillis(zone)
        val to = spanEnd.plusDays(60).startMillis(zone)
        val times = MutableList(rnd.nextInt(400)) { from + (rnd.nextDouble() * (to - from)).toLong() }
        times += startDate.startMillis(zone).let { listOf(it, it - 1) }
        var b = spanStart.withDayOfMonth(1)
        while (b.isBefore(spanEnd)) {
            val ms = b.startMillis(zone)
            times += listOf(ms, ms - 1, ms + 1)
            b = b.plusMonths(1)
        }
        times += times.take(10) // same timestamp, different id
        val ids = (1L..times.size).shuffled(rnd)
        return times.mapIndexed { i, ts ->
            Txn(
                id = ids[i],
                amount = 1L + rnd.nextInt(2_000_000),
                type = if (rnd.nextInt(10) < 3) TxType.INCOME else TxType.EXPENSE,
                timestamp = ts,
                categoryId = rnd.nextInt(7).let { if (it == 0) null else it.toLong() },
                excluded = rnd.nextInt(10) == 0,
            )
        }.shuffled(rnd)
    }
}

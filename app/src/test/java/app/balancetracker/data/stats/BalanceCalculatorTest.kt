package app.balancetracker.data.stats

import app.balancetracker.data.db.LoanKind
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneOffset

class BalanceCalculatorTest {

    private val zone = ZoneOffset.UTC
    private var nextId = 1L

    private fun tx(
        date: String,
        amount: Long,
        type: TxType = TxType.EXPENSE,
        category: Long? = 10,
        excluded: Boolean = false,
        time: String = "12:00",
    ) = Txn(
        id = nextId++,
        amount = amount,
        type = type,
        timestamp = LocalDateTime.parse("${date}T$time").toInstant(zone).toEpochMilli(),
        categoryId = category,
        excluded = excluded,
    )

    private val calc = BalanceCalculator(1_000_000, LocalDate.parse("2026-01-01"), zone)

    @Test
    fun first_month_opening_is_initial_balance_and_header_matches_excel_row_4() {
        val txns = listOf(
            tx("2026-01-01", 10_000_000, TxType.INCOME, category = 1), // Monthly income
            tx("2026-01-05", 200_000, TxType.INCOME, category = 2), // Extra money
            tx("2026-01-05", 50_000),
            tx("2026-01-20", 1_500_000, category = 11),
        )
        val m = calc.month(YearMonth.of(2026, 1), txns)!!
        assertEquals(1_000_000, m.opening)
        assertEquals(10_200_000, m.income) // G4 = monthly income + extra
        assertEquals(1_550_000, m.spending) // J4
        assertEquals(8_650_000, m.net) // M4
        assertEquals(9_650_000, m.closing) // P4
        assertEquals(mapOf<Long?, Long>(10L to 50_000, 11L to 1_500_000), m.spendingByCategory) // row 40
        assertEquals(mapOf<Long?, Long>(1L to 10_000_000, 2L to 200_000), m.incomeByCategory)
    }

    @Test
    fun opening_chains_from_previous_month_closing() {
        val txns = listOf(
            tx("2026-01-10", 300_000),
            tx("2026-02-03", 2_000_000, TxType.INCOME),
            tx("2026-02-04", 100_000),
        )
        val jan = calc.month(YearMonth.of(2026, 1), txns)!!
        val feb = calc.month(YearMonth.of(2026, 2), txns)!!
        val mar = calc.month(YearMonth.of(2026, 3), txns)!!
        assertEquals(700_000, jan.closing)
        assertEquals(jan.closing, feb.opening)
        assertEquals(2_600_000, feb.closing)
        assertEquals(feb.closing, mar.opening) // empty month keeps the balance
        assertEquals(mar.opening, mar.closing)
    }

    @Test
    fun daily_running_balance_like_column_v() {
        val txns = listOf(
            tx("2026-01-02", 100_000, time = "08:00"),
            tx("2026-01-02", 40_000, time = "19:00"),
            tx("2026-01-03", 500_000, TxType.INCOME),
            tx("2026-01-07", 60_000),
        )
        val days = calc.month(YearMonth.of(2026, 1), txns)!!.days
        assertEquals(listOf(2, 3, 7), days.map { it.date.dayOfMonth })
        assertEquals(listOf(140_000L, 0L, 60_000L), days.map { it.spending })
        assertEquals(listOf(0L, 500_000L, 0L), days.map { it.income })
        assertEquals(listOf(860_000L, 1_360_000L, 1_300_000L), days.map { it.balance })
        assertEquals(2, days[0].transactions.size)
    }

    @Test
    fun day_two_is_counted_once_not_like_the_excel_gas_bug() {
        val m = calc.month(YearMonth.of(2026, 1), listOf(tx("2026-01-02", 70_000)))!!
        assertEquals(70_000, m.spending)
    }

    @Test
    fun excluded_and_before_start_are_ignored() {
        val c = BalanceCalculator(500_000, LocalDate.parse("2026-03-15"), zone)
        val txns = listOf(
            tx("2026-03-10", 999_999), // before start date, same month
            tx("2026-02-01", 999_999), // before start month
            tx("2026-03-16", 100_000, excluded = true),
            tx("2026-03-20", 50_000),
        )
        assertNull(c.month(YearMonth.of(2026, 2), txns))
        val mar = c.month(YearMonth.of(2026, 3), txns)!!
        assertEquals(500_000, mar.opening)
        assertEquals(50_000, mar.spending)
        assertEquals(450_000, mar.closing)
    }

    @Test
    fun year_summary_matches_summary_sheet() {
        val c = BalanceCalculator(1_000_000, LocalDate.parse("2026-03-01"), zone)
        val txns = listOf(
            tx("2026-03-01", 5_000_000, TxType.INCOME, category = 1),
            tx("2026-03-02", 200_000, category = 10),
            tx("2026-07-09", 300_000, category = 11),
            tx("2026-07-10", 100_000, category = null),
            tx("2026-12-31", 400_000, TxType.INCOME, category = 2),
            tx("2027-01-02", 9_999_999), // next year
        )
        val y = c.year(2026, txns)
        assertEquals(12, y.months.size)
        assertNull(y.months[0])
        assertNull(y.months[1])
        assertEquals(1_000_000L, y.opening)
        assertEquals(5_400_000, y.income)
        assertEquals(600_000, y.spending)
        assertEquals(4_800_000, y.net)
        assertEquals(5_800_000L, y.closing) // = December closing
        assertEquals(y.months[11]!!.closing, y.closing)
        assertEquals(mapOf<Long?, Long>(10L to 200_000, 11L to 300_000, null to 100_000), y.spendingByCategory)
        assertEquals(mapOf<Long?, Long>(1L to 5_000_000, 2L to 400_000), y.incomeByCategory)

        // next year opens with this year's closing
        val next = c.year(2027, txns)
        assertEquals(5_800_000L, next.opening)
        assertEquals(5_800_000L - 9_999_999, next.closing)
    }

    @Test
    fun day_summary_has_opening_closing_and_categories() {
        val txns = listOf(
            tx("2026-01-01", 2_000_000, TxType.INCOME, category = 1),
            tx("2026-01-05", 30_000, category = 10, time = "07:30"),
            tx("2026-01-05", 120_000, category = 11, time = "12:15"),
            tx("2026-01-05", 45_000, category = 10, time = "19:00"),
            tx("2026-01-05", 500_000, excluded = true),
            tx("2026-01-06", 99_000),
        )
        val d = calc.day(LocalDate.parse("2026-01-05"), txns)!!
        assertEquals(3_000_000, d.opening)
        assertEquals(195_000, d.spending)
        assertEquals(0, d.income)
        assertEquals(2_805_000, d.closing)
        assertEquals(mapOf<Long?, Long>(10L to 75_000, 11L to 120_000), d.spendingByCategory)
        assertEquals(listOf(30_000L, 120_000L, 45_000L), d.transactions.map { it.amount })

        // a day without transactions keeps the balance
        val empty = calc.day(LocalDate.parse("2026-01-04"), txns)!!
        assertEquals(3_000_000, empty.opening)
        assertEquals(empty.opening, empty.closing)
        assertNull(calc.day(LocalDate.parse("2025-12-31"), txns))
    }

    private fun loan(date: String, amount: Long, kind: LoanKind) = tx(date, amount, kind.type, category = null).copy(loan = kind, personId = 1)

    @Test
    fun lent_and_debt_move_the_balance_but_are_not_income_or_spending() {
        val txns = listOf(
            tx("2026-01-01", 10_000_000, TxType.INCOME, category = 1),
            tx("2026-01-02", 50_000),
            loan("2026-01-02", 500_000, LoanKind.LEND),
            loan("2026-01-10", 2_000_000, LoanKind.BORROW),
            loan("2026-01-20", 200_000, LoanKind.LENT_REPAID),
            loan("2026-01-25", 1_000_000, LoanKind.DEBT_REPAID),
            loan("2026-02-03", 100_000, LoanKind.LEND),
        )
        val jan = calc.month(YearMonth.of(2026, 1), txns)!!
        assertEquals(10_000_000, jan.income)
        assertEquals(50_000, jan.spending)
        assertEquals(mapOf<Long?, Long>(10L to 50_000), jan.spendingByCategory) // no "No category" from lent / debt
        assertEquals(-500_000L + 2_000_000 + 200_000 - 1_000_000, jan.loanNet)
        assertEquals(1_000_000L + 10_000_000 - 50_000 + 700_000, jan.closing)
        // running balance per day includes them
        val day2 = jan.days.first { it.date == LocalDate.parse("2026-01-02") }
        assertEquals(1_000_000L + 10_000_000 - 50_000 - 500_000, day2.balance)
        assertEquals(-500_000L, day2.loanNet)
        assertEquals(jan.closing, jan.days.last().balance)

        // the next month opens from that closing
        val feb = calc.month(YearMonth.of(2026, 2), txns)!!
        assertEquals(jan.closing, feb.opening)
        assertEquals(feb.opening - 100_000, feb.closing)

        val d = calc.day(LocalDate.parse("2026-01-02"), txns)!!
        assertEquals(50_000, d.spending)
        assertEquals(-500_000L, d.loanNet)
        assertEquals(d.opening + d.net + d.loanNet, d.closing)
        assertEquals(2, d.transactions.size)

        val y = calc.year(2026, txns)
        assertEquals(50_000, y.spending)
        assertEquals(600_000L, y.loanNet)
        assertEquals(feb.closing, y.closing)
    }
}

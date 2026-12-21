package app.balancetracker.data

import app.balancetracker.data.db.BankLoan
import app.balancetracker.data.db.BankLoanPart
import app.balancetracker.data.db.BankLoanRate
import app.balancetracker.data.db.DayCount
import app.balancetracker.data.db.LoanKind
import app.balancetracker.data.db.RepaymentMethod
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class LoanScheduleTest {
    private val start = LocalDate.of(2026, 1, 1)
    private val utc = ZoneOffset.UTC

    private fun loan(
        principal: Long = 100_000_000,
        months: Int = 12,
        method: RepaymentMethod = RepaymentMethod.EQUAL_PRINCIPAL,
        dayCount: DayCount = DayCount.MONTHLY,
        firstDue: LocalDate = start.plusMonths(1),
        openingPrincipal: Long? = null,
        openingDay: LocalDate? = null,
    ) = BankLoan(
        id = 1, name = "Car", principal = principal, startEpochDay = start.toEpochDay(), termMonths = months,
        method = method, dayCount = dayCount, firstDueEpochDay = firstDue.toEpochDay(),
        openingPrincipal = openingPrincipal, openingEpochDay = openingDay?.toEpochDay(),
    )

    private fun rates(vararg r: Pair<LocalDate, Int>) = r.map { (d, bp) -> BankLoanRate(loanId = 1, fromEpochDay = d.toEpochDay(), annualRateBp = bp) }

    private fun row(part: BankLoanPart, amount: Long, no: Int?, day: LocalDate = start) = Txn(
        amount = amount,
        type = if (part == BankLoanPart.DISBURSEMENT) TxType.INCOME else TxType.EXPENSE,
        timestamp = day.atTime(12, 0).toInstant(utc).toEpochMilli(),
        categoryId = null,
        loan = when (part) {
            BankLoanPart.DISBURSEMENT -> LoanKind.BORROW
            BankLoanPart.PRINCIPAL -> LoanKind.DEBT_REPAID
            else -> null
        },
        bankLoanId = 1,
        loanPart = part,
        installmentNo = no,
    )

    private fun schedule(l: BankLoan, r: List<BankLoanRate>, rows: List<Txn> = emptyList(), today: LocalDate = start) =
        LoanSchedule.of(l, r, rows, today, utc)

    @Test
    fun equal_principal_interest_on_what_is_still_owed() {
        // 100M at 12 % for 12 months: 6.5M interest (the sources' example)
        val s = schedule(loan(), rates(start to 1200))
        assertEquals(12, s.installments.size)
        assertEquals(100_000_000L, s.installments.sumOf { it.principal })
        assertEquals(6_500_000.0, s.installments.sumOf { it.interest }.toDouble(), 10.0)
        assertEquals(1_000_000L, s.installments[0].interest)
        assertEquals(8_333_333L, s.installments[0].principal)
        // payments go down
        assertTrue(s.installments.first().total > s.installments.last().total)
        assertEquals(0L, s.installments.last().remainingAfter)
    }

    @Test
    fun flat_rate_interest_on_the_amount_borrowed() {
        // same loan as a flat rate: 12M interest
        val s = schedule(loan(method = RepaymentMethod.FLAT), rates(start to 1200))
        assertEquals(12_000_000L, s.installments.sumOf { it.interest })
        assertEquals(100_000_000L, s.installments.sumOf { it.principal })
        assertTrue(s.installments.all { it.interest == 1_000_000L })
    }

    @Test
    fun annuity_same_payment_every_month() {
        // 500M at 14 % over 24 months: 24,006,441.63 a month (textbook example ×1000)
        val s = schedule(loan(principal = 500_000_000, months = 24, method = RepaymentMethod.ANNUITY), rates(start to 1400))
        assertEquals(24_006_442L, LoanSchedule.annuityPayment(500_000_000, 1400, 24))
        assertEquals(24, s.installments.size)
        s.installments.dropLast(1).forEach { assertEquals(24_006_442L, it.total) }
        assertEquals(24_006_442.0, s.installments.last().total.toDouble(), 30.0)
        assertEquals(500_000_000L, s.installments.sumOf { it.principal })
        // the interest part shrinks, the principal part grows
        assertTrue(s.installments.first().interest > s.installments.last().interest)
        assertTrue(s.installments.first().principal < s.installments.last().principal)
    }

    @Test
    fun annuity_by_actual_days_keeps_payments_even_over_a_long_loan() {
        // 1.5B over 20 years, 7.9 % for a year then 11.5 %: payments stay within 0.5 % of each other, the last one too
        val l = loan(principal = 1_500_000_000, months = 240, method = RepaymentMethod.ANNUITY, dayCount = DayCount.ACTUAL_365)
        val s = schedule(l, rates(start to 790, start.plusYears(1) to 1150))
        val later = s.installments.drop(12).map { it.total }
        assertTrue("${later.minOrNull()}..${later.maxOrNull()}", later.max() <= later.min() * 1.005)
        assertEquals(1_500_000_000L, s.installments.sumOf { it.principal })
        assertEquals(240, s.installments.size)
    }

    @Test
    fun interest_only_repays_principal_at_the_end() {
        val s = schedule(loan(months = 6, method = RepaymentMethod.INTEREST_ONLY), rates(start to 1200))
        assertTrue(s.installments.dropLast(1).all { it.principal == 0L && it.interest == 1_000_000L })
        assertEquals(100_000_000L, s.installments.last().principal)
    }

    @Test
    fun actual_days_split_by_a_rate_change() {
        // 30 days: 10 at 12 %, 20 at 24 %
        val from = LocalDate.of(2026, 3, 1)
        val i = LoanSchedule.interest(100_000_000, rates(start to 1200, from.plusDays(10) to 2400), from, from.plusDays(30), DayCount.ACTUAL_365)
        assertEquals(1_643_836L, i) // 100M × (1200×10 + 2400×20) / (10000 × 365)
        // 31 days at 12 %
        assertEquals(1_019_178L, LoanSchedule.interest(100_000_000, rates(start to 1200), from, from.plusDays(31), DayCount.ACTUAL_365))
    }

    @Test
    fun floating_rate_after_promotion_changes_later_payments() {
        val l = loan(principal = 120_000_000, months = 12, method = RepaymentMethod.ANNUITY)
        val fixed = schedule(l, rates(start to 800))
        val floating = schedule(l, rates(start to 800, start.plusMonths(6) to 1200))
        assertEquals(fixed.installments[0].total, floating.installments[0].total)
        assertEquals(fixed.installments[5].total, floating.installments[5].total)
        assertTrue(floating.installments[6].total > fixed.installments[6].total)
        assertEquals(1200, floating.installments[6].rateBp)
        assertEquals(120_000_000L, floating.installments.sumOf { it.principal })
    }

    @Test
    fun due_dates_keep_the_day_or_use_the_month_end() {
        val l = loan(firstDue = LocalDate.of(2027, 1, 31))
        assertEquals(LocalDate.of(2027, 1, 31), LoanSchedule.dueDate(l, 1))
        assertEquals(LocalDate.of(2027, 2, 28), LoanSchedule.dueDate(l, 2))
        assertEquals(LocalDate.of(2027, 3, 31), LoanSchedule.dueDate(l, 3))
    }

    @Test
    fun recorded_payment_keeps_its_amounts_and_later_ones_follow_what_is_owed() {
        val l = loan(principal = 12_000_000, months = 12)
        val rows = listOf(row(BankLoanPart.PRINCIPAL, 3_000_000, 1), row(BankLoanPart.INTEREST, 50_000, 1), row(BankLoanPart.FEE, 10_000, 1))
        val s = schedule(l, rates(start to 0), rows, today = start.plusMonths(1))
        val first = s.installments[0]
        assertEquals(InstallmentStatus.PAID, first.status)
        assertEquals(3_000_000L, first.principal)
        assertEquals(50_000L, first.interest)
        assertEquals(10_000L, first.fee)
        assertEquals(818_182L, s.installments[1].principal) // 9M over 11 months
        assertEquals(12_000_000L, s.installments.sumOf { it.principal })
        assertEquals(9_000_000L, s.remaining)
        assertEquals(50_000L, s.interestPaid)
        assertEquals(10_000L, s.feesPaid)
        assertEquals(2, s.next?.no)
    }

    @Test
    fun unpaid_past_installments_are_overdue() {
        val s = schedule(loan(), rates(start to 1200), today = LocalDate.of(2026, 3, 15))
        assertEquals(listOf(1, 2), s.overdue.map { it.no })
        assertEquals(1, s.next?.no)
        assertEquals(InstallmentStatus.UPCOMING, s.installments[2].status)
    }

    @Test
    fun loan_taken_before_the_app_starts_from_what_is_still_owed() {
        val l = loan(principal = 120_000_000, openingPrincipal = 50_000_000, openingDay = LocalDate.of(2026, 7, 15))
        val s = schedule(l, rates(start to 0), today = LocalDate.of(2026, 8, 10))
        assertTrue(s.installments.take(6).all { it.status == InstallmentStatus.BEFORE_TRACKING })
        assertEquals(InstallmentStatus.OVERDUE, s.installments[6].status) // due 1 August
        assertEquals(8_333_333L, s.installments[6].principal) // 50M over the 6 months left
        assertEquals(50_000_000L, s.installments.drop(6).sumOf { it.principal })
        assertEquals(50_000_000L, s.remaining)
        assertEquals(7, s.next?.no)
    }

    @Test
    fun paid_off_when_everything_is_recorded() {
        val l = loan(principal = 3_000_000, months = 3)
        val rows = (1..3).map { row(BankLoanPart.PRINCIPAL, 1_000_000, it) } + row(BankLoanPart.DISBURSEMENT, 3_000_000, null)
        val s = schedule(l, rates(start to 0), rows, today = start.plusYears(1))
        assertTrue(s.paidOff)
        assertNull(s.next)
        assertEquals(3_000_000L, s.received)
        assertEquals(1f, s.progress)
    }

    @Test
    fun paying_less_adds_the_rest_to_a_later_installment() {
        val l = loan(principal = 2_000_000, months = 2)
        val rows = listOf(row(BankLoanPart.PRINCIPAL, 1_000_000, 1), row(BankLoanPart.PRINCIPAL, 500_000, 2))
        val s = schedule(l, rates(start to 0), rows, today = start.plusMonths(2))
        assertEquals(3, s.installments.size)
        assertEquals(500_000L, s.installments[2].principal)
        assertFalse(s.paidOff)
    }

    @Test
    fun extra_principal_shortens_the_schedule_amounts() {
        val l = loan(principal = 12_000_000, months = 12)
        val rows = listOf(row(BankLoanPart.PRINCIPAL, 6_000_000, null, day = start.plusDays(5)))
        val s = schedule(l, rates(start to 0), rows)
        assertEquals(500_000L, s.installments[0].principal) // 6M left over 12 months
        assertEquals(6_000_000L, s.remaining)
    }

    @Test
    fun rates_parse_and_print() {
        assertEquals(1050, LoanSchedule.parseRate("10.5"))
        assertEquals(1050, LoanSchedule.parseRate("10,50"))
        assertEquals(1200, LoanSchedule.parseRate("12"))
        assertEquals(7, LoanSchedule.parseRate("0.07"))
        assertNull(LoanSchedule.parseRate("101"))
        assertNull(LoanSchedule.parseRate("1.234"))
        assertNull(LoanSchedule.parseRate(""))
        assertEquals("10.5", LoanSchedule.rateText(1050))
        assertEquals("12", LoanSchedule.rateText(1200))
        assertEquals("0.07", LoanSchedule.rateText(7))
    }
}

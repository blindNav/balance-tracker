package app.balancetracker.data

import app.balancetracker.data.db.BankLoan
import app.balancetracker.data.db.BankLoanPart
import app.balancetracker.data.db.BankLoanRate
import app.balancetracker.data.db.DayCount
import app.balancetracker.data.db.RepaymentMethod
import app.balancetracker.data.db.Txn
import java.math.BigInteger
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.pow
import kotlin.math.roundToLong

enum class InstallmentStatus {
    /** Due before the loan was added to the app (a loan taken earlier): taken as paid, amounts as scheduled. */
    BEFORE_TRACKING,

    /** Recorded: the amounts are the ones the user entered. */
    PAID,

    /** Due date passed, nothing recorded. */
    OVERDUE,

    /** Due today or later. */
    UPCOMING,
}

/** One monthly installment: what was paid ([InstallmentStatus.PAID]), or what the schedule expects. */
data class Installment(
    /** 1 = first. */
    val no: Int,
    val due: LocalDate,
    val principal: Long,
    val interest: Long,
    val fee: Long,
    val status: InstallmentStatus,
    /** Yearly rate at the start of the installment's period, in basis points. */
    val rateBp: Int,
    /** Principal still owed after this installment. */
    val remainingAfter: Long,
) {
    val total: Long get() = principal + interest + fee
    val open: Boolean get() = status == InstallmentStatus.OVERDUE || status == InstallmentStatus.UPCOMING
}

/** A bank loan with its schedule and what was paid so far (see [LoanSchedule.of]). */
data class LoanState(
    val loan: BankLoan,
    val rates: List<BankLoanRate>,
    val installments: List<Installment>,
    /** Money received into an account (0 when it went straight to a seller, or the loan is older than the app). */
    val received: Long,
    /** Principal repaid in the app. */
    val principalPaid: Long,
    val interestPaid: Long,
    val feesPaid: Long,
) {
    /** What the app tracks from: the amount borrowed, or what was still owed when the loan was added. */
    val startPrincipal: Long get() = loan.openingPrincipal ?: loan.principal

    /** Principal still owed. */
    val remaining: Long get() = (startPrincipal - principalPaid).coerceAtLeast(0)

    /** The first installment not paid yet (it may be overdue); null when nothing is left. */
    val next: Installment? get() = installments.firstOrNull { it.open }

    val overdue: List<Installment> get() = installments.filter { it.status == InstallmentStatus.OVERDUE }

    /** Interest the schedule still expects (an estimate: floating rates and actual amounts differ). */
    val interestToCome: Long get() = installments.filter { it.open }.sumOf { it.interest }

    val paidOff: Boolean get() = remaining == 0L && next == null

    /** Due date of the last installment. */
    val payoff: LocalDate? get() = installments.lastOrNull()?.due

    /** How much of the principal is repaid, 0..1 (for a progress bar). */
    val progress: Float get() = if (loan.principal <= 0) 1f else ((loan.principal - remaining).toFloat() / loan.principal).coerceIn(0f, 1f)

    /** Yearly rate on [day], in basis points. */
    fun rateOn(day: LocalDate): Int = LoanSchedule.rateOn(rates, day.toEpochDay())
}

/**
 * Bank-loan maths: due dates, interest and the schedule. Amounts are whole VND (rounded half up).
 *
 * The schedule is worked out again from the terms every time: installments the user recorded keep
 * their real amounts, and the ones after them start from the principal really still owed. So a
 * floating rate, a different amount or a missed month all show up in the later installments.
 */
object LoanSchedule {
    private const val BP_PER_UNIT = 10_000L
    private const val DAYS_PER_YEAR = 365L
    private const val MONTHS_PER_YEAR = 12L
    private const val AVERAGE_MONTH_DAYS = 365.25 / 12

    /** A loan never has more installments than this, also after missed payments (keeps a damaged loan from looping). */
    private const val MAX_EXTRA_INSTALLMENTS = 600

    /** Due date of installment [no] (1 = first): the first due date's day of each month, or the month's last day. */
    fun dueDate(loan: BankLoan, no: Int): LocalDate {
        val first = LocalDate.ofEpochDay(loan.firstDueEpochDay)
        val ym = YearMonth.from(first).plusMonths((no - 1).toLong())
        return ym.atDay(minOf(first.dayOfMonth, ym.lengthOfMonth()))
    }

    /** The rate in effect on [epochDay]: the latest one starting on or before it (else the first one; 0 without rates). */
    fun rateOn(rates: List<BankLoanRate>, epochDay: Long): Int {
        val sorted = rates.sortedBy { it.fromEpochDay }
        return sorted.lastOrNull { it.fromEpochDay <= epochDay }?.annualRateBp ?: sorted.firstOrNull()?.annualRateBp ?: 0
    }

    /**
     * Interest on [balance] from [from] (included) to [to] (not included). [DayCount.ACTUAL_365]
     * counts the days at each rate (a rate change in the period splits it); [DayCount.MONTHLY] is
     * one month at the rate on [from].
     */
    fun interest(balance: Long, rates: List<BankLoanRate>, from: LocalDate, to: LocalDate, dayCount: DayCount): Long {
        if (balance <= 0) return 0L
        return when (dayCount) {
            DayCount.MONTHLY -> divRound(big(balance) * big(rateOn(rates, from.toEpochDay())), big(BP_PER_UNIT * MONTHS_PER_YEAR))
            DayCount.ACTUAL_365 -> {
                // Σ rate × days over the parts of the period with one rate each
                val start = from.toEpochDay()
                val end = to.toEpochDay()
                if (end <= start) return 0L
                val bounds = (rates.map { it.fromEpochDay }.filter { it in (start + 1) until end } + start + end).distinct().sorted()
                var rateDays = BigInteger.ZERO
                for (i in 0 until bounds.size - 1) {
                    rateDays += big(rateOn(rates, bounds[i])) * big(bounds[i + 1] - bounds[i])
                }
                divRound(big(balance) * rateDays, big(BP_PER_UNIT * DAYS_PER_YEAR))
            }
        }
    }

    /**
     * Equal monthly payment that repays [balance] in [n] months at [rateBp] a year. The monthly rate
     * is rate / 12, or for [DayCount.ACTUAL_365] rate × an average month's days (365.25 / 12) / 365:
     * months average a little more than 1/12 of 365 days, and with rate / 12 the shortfall would
     * pile up into a much larger last payment on a long loan.
     */
    fun annuityPayment(balance: Long, rateBp: Int, n: Int, dayCount: DayCount = DayCount.MONTHLY): Long {
        if (balance <= 0) return 0L
        if (n <= 1) return balance
        if (rateBp <= 0) return divRound(big(balance), big(n.toLong()))
        val yearly = rateBp.toDouble() / BP_PER_UNIT
        val i = when (dayCount) {
            DayCount.MONTHLY -> yearly / MONTHS_PER_YEAR
            DayCount.ACTUAL_365 -> yearly * AVERAGE_MONTH_DAYS / DAYS_PER_YEAR
        }
        return (balance * i / (1 - (1 + i).pow(-n))).roundToLong()
    }

    /**
     * The loan's installments and totals. [rows] are the loan's transactions; [today] decides which
     * unpaid installments are overdue. [zone] turns row times into dates (extra principal payments).
     */
    fun of(
        loan: BankLoan,
        rates: List<BankLoanRate>,
        rows: List<Txn>,
        today: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): LoanState {
        val sortedRates = rates.sortedBy { it.fromEpochDay }
        val paid = rows.filter { it.installmentNo != null && it.loanPart != BankLoanPart.DISBURSEMENT }.groupBy { it.installmentNo!! }
        val lastRecorded = paid.keys.maxOrNull() ?: 0
        // principal paid outside an installment (prepayment), applied before the next installment after it
        val extras = rows
            .filter { it.loanPart == BankLoanPart.PRINCIPAL && it.installmentNo == null }
            .map { Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate() to it.amount }
            .sortedBy { it.first }
        var extraIdx = 0

        val n = loan.termMonths.coerceAtLeast(1)
        val openingDay = loan.openingEpochDay?.let(LocalDate::ofEpochDay)
        val start = LocalDate.ofEpochDay(loan.startEpochDay)
        var opened = loan.openingPrincipal == null
        var balance = loan.principal
        var payment: Long? = null // annuity payment in use; null = work it out again
        var paymentRate = -1
        val out = ArrayList<Installment>()

        var k = 1
        while (k <= n + MAX_EXTRA_INSTALLMENTS) {
            val due = dueDate(loan, k)
            val before = !opened && openingDay != null && due < openingDay && k <= n
            if (!opened && !before) {
                balance = loan.openingPrincipal ?: balance
                opened = true
                payment = null
            }
            if (opened) {
                while (extraIdx < extras.size && extras[extraIdx].first < due) {
                    balance -= extras[extraIdx].second
                    extraIdx++
                    payment = null
                }
            }
            if (balance <= 0 && opened && k > lastRecorded) break

            val from = if (k == 1) start else dueDate(loan, k - 1)
            val rateBp = rateOn(sortedRates, from.toEpochDay())
            val left = (n - k + 1).coerceAtLeast(1)
            val owed = balance.coerceAtLeast(0)
            val expectedInterest = when (loan.method) {
                RepaymentMethod.FLAT -> if (owed > 0) divRound(big(loan.principal) * big(rateBp), big(BP_PER_UNIT * MONTHS_PER_YEAR)) else 0L
                else -> interest(owed, sortedRates, from, due, loan.dayCount)
            }
            val expectedPrincipal = when (loan.method) {
                RepaymentMethod.EQUAL_PRINCIPAL, RepaymentMethod.FLAT -> if (left == 1) owed else divRound(big(owed), big(left.toLong()))
                RepaymentMethod.ANNUITY -> {
                    // By actual days each month's interest differs a little: the payment is worked out
                    // again every month (it moves by a few đồng), so the last one is not much larger.
                    if (payment == null || rateBp != paymentRate || loan.dayCount == DayCount.ACTUAL_365) {
                        payment = annuityPayment(owed, rateBp, left, loan.dayCount)
                        paymentRate = rateBp
                    }
                    if (left == 1) owed else (payment ?: 0L) - expectedInterest
                }
                RepaymentMethod.INTEREST_ONLY -> if (left == 1) owed else 0L
            }.coerceIn(0L, owed)

            val recorded = paid[k]
            if (recorded != null && !before) {
                val p = recorded.filter { it.loanPart == BankLoanPart.PRINCIPAL }.sumOf { it.amount }
                val i = recorded.filter { it.loanPart == BankLoanPart.INTEREST }.sumOf { it.amount }
                val f = recorded.filter { it.loanPart == BankLoanPart.FEE }.sumOf { it.amount }
                // a different amount than planned: later payments are worked out again from what is owed
                if (p != expectedPrincipal) payment = null
                balance -= p
                out += Installment(k, due, p, i, f, InstallmentStatus.PAID, rateBp, balance.coerceAtLeast(0))
            } else {
                balance -= expectedPrincipal
                val status = when {
                    before -> InstallmentStatus.BEFORE_TRACKING
                    due < today -> InstallmentStatus.OVERDUE
                    else -> InstallmentStatus.UPCOMING
                }
                out += Installment(k, due, expectedPrincipal, expectedInterest, 0, status, rateBp, balance.coerceAtLeast(0))
            }
            k++
        }

        return LoanState(
            loan = loan,
            rates = sortedRates,
            installments = out,
            received = rows.filter { it.loanPart == BankLoanPart.DISBURSEMENT }.sumOf { it.amount },
            principalPaid = rows.filter { it.loanPart == BankLoanPart.PRINCIPAL }.sumOf { it.amount },
            interestPaid = rows.filter { it.loanPart == BankLoanPart.INTEREST }.sumOf { it.amount },
            feesPaid = rows.filter { it.loanPart == BankLoanPart.FEE }.sumOf { it.amount },
        )
    }

    /** Parses a yearly rate typed as "10.5" / "10,5" (%, at most 2 decimals) into basis points; null if not valid (0–100 %). */
    fun parseRate(text: String): Int? {
        val t = text.trim().replace(',', '.')
        if (!Regex("""\d{1,3}(\.\d{0,2})?""").matches(t)) return null
        val parts = t.split('.')
        val whole = parts[0].toInt()
        val frac = parts.getOrNull(1).orEmpty().padEnd(2, '0').toInt()
        return (whole * 100 + frac).takeIf { it in 0..10_000 }
    }

    /** Basis points as a rate to type or show: 1050 → "10.5", 1200 → "12". */
    fun rateText(bp: Int): String {
        val whole = bp / 100
        val frac = bp % 100
        return when {
            frac == 0 -> "$whole"
            frac % 10 == 0 -> "$whole.${frac / 10}"
            else -> "$whole.${frac.toString().padStart(2, '0')}"
        }
    }

    private fun big(v: Long) = BigInteger.valueOf(v)
    private fun big(v: Int) = BigInteger.valueOf(v.toLong())

    /** num / den rounded half up (both ≥ 0). */
    private fun divRound(num: BigInteger, den: BigInteger): Long = (num + den.shiftRight(1)).divide(den).toLong()
}

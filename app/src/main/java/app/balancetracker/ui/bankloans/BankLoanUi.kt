package app.balancetracker.ui.bankloans

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.balancetracker.R
import app.balancetracker.data.Installment
import app.balancetracker.data.InstallmentStatus
import app.balancetracker.data.LoanSchedule
import app.balancetracker.data.LoanState
import app.balancetracker.data.db.BankLoanPart
import app.balancetracker.data.db.RepaymentMethod
import app.balancetracker.data.db.Txn
import app.balancetracker.ui.components.SectionCard
import app.balancetracker.ui.formatDate
import app.balancetracker.ui.formatVnd
import app.balancetracker.ui.loans.LoanColor
import app.balancetracker.ui.theme.IncomeColor
import java.time.LocalDate

@get:StringRes
val RepaymentMethod.label: Int
    get() = when (this) {
        RepaymentMethod.EQUAL_PRINCIPAL -> R.string.method_equal_principal
        RepaymentMethod.ANNUITY -> R.string.method_annuity
        RepaymentMethod.FLAT -> R.string.method_flat
        RepaymentMethod.INTEREST_ONLY -> R.string.method_interest_only
    }

@get:StringRes
val RepaymentMethod.hint: Int
    get() = when (this) {
        RepaymentMethod.EQUAL_PRINCIPAL -> R.string.method_equal_principal_hint
        RepaymentMethod.ANNUITY -> R.string.method_annuity_hint
        RepaymentMethod.FLAT -> R.string.method_flat_hint
        RepaymentMethod.INTEREST_ONLY -> R.string.method_interest_only_hint
    }

/** "10.5 % a year". */
@Composable
fun rateLabel(bp: Int): String = stringResource(R.string.bank_loan_rate_value, LoanSchedule.rateText(bp))

/** An installment's status in words and its color. */
@Composable
fun statusOf(i: Installment, today: LocalDate): Pair<String, Color> = when (i.status) {
    InstallmentStatus.PAID -> stringResource(R.string.status_paid) to IncomeColor
    InstallmentStatus.BEFORE_TRACKING -> stringResource(R.string.status_before_app) to MaterialTheme.colorScheme.outline
    InstallmentStatus.OVERDUE -> stringResource(R.string.status_overdue) to MaterialTheme.colorScheme.error
    InstallmentStatus.UPCOMING ->
        if (i.due == today) stringResource(R.string.status_due_today) to MaterialTheme.colorScheme.primary
        else stringResource(R.string.status_upcoming) to MaterialTheme.colorScheme.onSurfaceVariant
}

/** "Principal 8.333.333 ₫ · interest 1.000.000 ₫ · fee 50.000 ₫". */
@Composable
fun splitText(i: Installment): String {
    val base = stringResource(R.string.bank_loan_split, formatVnd(i.principal), formatVnd(i.interest))
    return if (i.fee > 0) base + " · " + stringResource(R.string.bank_loan_split_fee, formatVnd(i.fee)) else base
}

/** How a loan row reads in a list: "Principal · payment 5", "Money received"… */
@Composable
fun loanRowPart(t: Txn): String {
    val no = t.installmentNo
    return when (t.loanPart) {
        BankLoanPart.DISBURSEMENT, null -> stringResource(R.string.loan_row_received)
        BankLoanPart.PRINCIPAL -> if (no == null) stringResource(R.string.loan_row_principal_extra) else stringResource(R.string.loan_row_principal, no)
        BankLoanPart.INTEREST -> stringResource(R.string.loan_row_interest, no ?: 0)
        BankLoanPart.FEE -> stringResource(R.string.loan_row_fee, no ?: 0)
    }
}

/** Still owed, a progress bar, and the next payment (or paid off / closed). For the loan list. */
@Composable
fun LoanStateCard(s: LoanState, today: LocalDate, onClick: () -> Unit) {
    val l = s.loan
    val title = if (l.lender.isBlank()) l.name else "${l.name} · ${l.lender}"
    SectionCard(
        title,
        onClick = onClick,
        container = if (s.overdue.isNotEmpty() && !l.closed) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.bank_loans_owed))
            Text(formatVnd(s.remaining), fontWeight = FontWeight.SemiBold, color = LoanColor, style = MaterialTheme.typography.titleMedium)
        }
        LinearProgressIndicator(progress = { s.progress }, drawStopIndicator = {}, modifier = Modifier.fillMaxWidth())
        NextPaymentLines(s, today)
    }
}

/** The next payment, overdue payments, or "Paid off" / "Closed". */
@Composable
fun NextPaymentLines(s: LoanState, today: LocalDate, withName: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val next = s.next
        when {
            s.loan.closed -> Text(stringResource(R.string.bank_loans_closed), color = MaterialTheme.colorScheme.outline)
            next == null -> Text(stringResource(R.string.bank_loans_paid_off), color = IncomeColor)
            else -> {
                val text = if (withName) {
                    stringResource(R.string.bank_loans_next_named, s.loan.name, formatDate(next.due), formatVnd(next.total))
                } else {
                    stringResource(R.string.bank_loans_next, formatDate(next.due), formatVnd(next.total))
                }
                Text(text, color = if (next.due <= today) MaterialTheme.colorScheme.error else Color.Unspecified)
            }
        }
        val overdue = s.overdue.size
        if (overdue > 0 && !s.loan.closed) {
            Text(
                pluralStringResource(R.plurals.bank_loans_overdue, overdue, overdue),
                color = MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/**
 * Home: what is still owed on open loans, the soonest payment and how many are overdue. Shown only
 * with an open loan ([open] not empty).
 */
@Composable
fun BankLoansHomeCard(open: List<LoanState>, today: LocalDate, onClick: () -> Unit) {
    val overdue = open.sumOf { it.overdue.size }
    SectionCard(
        stringResource(R.string.bank_loans_title),
        onClick = onClick,
        container = if (overdue > 0) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.bank_loans_total_owed))
            Text(formatVnd(open.sumOf { it.remaining }), fontWeight = FontWeight.SemiBold, color = LoanColor)
        }
        val soonest = open.mapNotNull { s -> s.next?.let { s to it } }.minByOrNull { it.second.due }
        if (soonest != null) {
            val (s, next) = soonest
            Text(
                stringResource(R.string.bank_loans_next_named, s.loan.name, formatDate(next.due), formatVnd(next.total)),
                color = if (next.due <= today) MaterialTheme.colorScheme.error else Color.Unspecified,
            )
        }
        if (overdue > 0) {
            Text(pluralStringResource(R.plurals.bank_loans_overdue, overdue, overdue), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
        }
        Text(stringResource(R.string.bank_loans_see), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
    }
}

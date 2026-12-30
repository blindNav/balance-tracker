package app.balancetracker.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.balancetracker.R
import app.balancetracker.data.db.Account
import app.balancetracker.data.db.BankLoan
import app.balancetracker.data.db.BankLoanPart
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.Person
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import app.balancetracker.ui.accounts.TransferColor
import app.balancetracker.ui.accounts.accountName
import app.balancetracker.ui.bankloans.loanRowPart
import app.balancetracker.ui.formatDateTime
import app.balancetracker.ui.formatVnd
import app.balancetracker.ui.loans.LoanColor
import app.balancetracker.ui.loans.entryTitle
import app.balancetracker.ui.theme.ExpenseColor
import app.balancetracker.ui.theme.IncomeColor

/** Side padding + room at the bottom for the FAB (tabs of the main screen). */
fun tabContentPadding(padding: PaddingValues) = PaddingValues(
    start = 16.dp, end = 16.dp,
    top = padding.calculateTopPadding() + 8.dp,
    bottom = padding.calculateBottomPadding() + 88.dp,
)

/** A category's color as a dot; grey for no category. */
@Composable
fun ColorDot(color: Long?, size: Dp = 12.dp) {
    Box(Modifier.size(size).background(color?.let(::Color) ?: Color.Gray, CircleShape))
}

/** A label and an amount on one line; a long label wraps, the amount stays on one line at the end. */
@Composable
fun MoneyLine(label: String, value: Long, color: Color) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.weight(1f))
        Text(formatVnd(value), color = color, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/**
 * One transaction in a list (Home, Day, History, a person's entries). A lent / debt entry shows
 * its [person] instead of a category, a transfer the two accounts, a bank loan's row the loan (from
 * [bankLoans]) and which part of it the row is. With more than one account in [accounts], every
 * row names its account.
 */
@Composable
fun TxnRow(
    txn: Txn,
    category: Category?,
    onClick: () -> Unit,
    person: Person? = null,
    accounts: Map<Long, Account> = emptyMap(),
    bankLoans: Map<Long, BankLoan> = emptyMap(),
) {
    val income = txn.type == TxType.INCOME
    val loan = txn.loan
    val to = txn.toAccountId
    val bankLoanId = txn.bankLoanId
    // interest and fees are spending (category dot); money received and principal move the debt
    val bankDebt = bankLoanId != null && (txn.loanPart == BankLoanPart.PRINCIPAL || txn.loanPart == BankLoanPart.DISBURSEMENT)
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = {
            when {
                to != null -> Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = TransferColor, modifier = Modifier.size(16.dp))
                bankDebt -> Icon(Icons.Filled.DateRange, contentDescription = null, tint = LoanColor, modifier = Modifier.size(16.dp))
                loan != null -> Icon(Icons.Filled.Person, contentDescription = null, tint = LoanColor, modifier = Modifier.size(16.dp))
                else -> ColorDot(category?.color)
            }
        },
        supportingContent = {
            Column {
                Text(formatDateTime(txn.timestamp))
                txn.balanceAfter?.let {
                    Text(
                        stringResource(R.string.comp_balance_after, formatVnd(it)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (bankLoanId != null) Text(loanRowPart(txn))
                when {
                    to != null -> Text(stringResource(R.string.comp_transfer_accounts, accountName(accounts, txn.accountId), accountName(accounts, to)))
                    accounts.size > 1 -> Text(accountName(accounts, txn.accountId), color = MaterialTheme.colorScheme.primary)
                }
                if (!txn.note.isNullOrBlank()) Text(txn.note, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (txn.excluded && to == null) Text(stringResource(R.string.comp_not_counted_own_transfer), color = MaterialTheme.colorScheme.outline)
                // only rows before the start date have no balance once an initial balance is set
                if (!txn.excluded && txn.balanceAfter == null) {
                    Text(stringResource(R.string.comp_before_start), color = MaterialTheme.colorScheme.outline)
                } else if (loan != null && !txn.excluded) Text(stringResource(R.string.comp_balance_only), color = MaterialTheme.colorScheme.outline)
            }
        },
        trailingContent = {
            Text(
                // a transfer does not change the total: no sign
                if (to != null) formatVnd(txn.amount) else (if (income) "+" else "-") + formatVnd(txn.amount),
                color = when {
                    to != null -> TransferColor
                    txn.excluded -> MaterialTheme.colorScheme.outline
                    loan != null -> LoanColor
                    income -> IncomeColor
                    else -> ExpenseColor
                },
                fontWeight = FontWeight.SemiBold,
            )
        },
    ) {
        Text(
            when {
                to != null -> stringResource(R.string.comp_transfer_title)
                bankLoanId != null -> bankLoans[bankLoanId]?.name ?: stringResource(R.string.loan_unknown)
                loan != null -> loan.entryTitle(person?.name ?: stringResource(R.string.common_unknown_person))
                else -> category?.name ?: stringResource(R.string.common_no_category)
            },
        )
    }
}

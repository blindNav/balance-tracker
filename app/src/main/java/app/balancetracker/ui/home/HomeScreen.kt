package app.balancetracker.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.R
import app.balancetracker.ui.accounts.displayName
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.bankloans.BankLoansHomeCard
import app.balancetracker.ui.rememberToday
import app.balancetracker.ui.components.MoneyLine
import app.balancetracker.ui.components.SectionCard
import app.balancetracker.ui.components.TxnRow
import app.balancetracker.ui.components.tabContentPadding
import app.balancetracker.ui.formatVnd
import app.balancetracker.ui.loans.LoanTotalsCard
import app.balancetracker.ui.settings.UpdateBanner
import app.balancetracker.ui.theme.ExpenseColor
import app.balancetracker.ui.theme.IncomeColor
import java.time.LocalDate

/** Home tab: balance, this month, recent transactions. Scaffold / FAB live in MainScreen. */
@Composable
fun HomeTab(
    padding: PaddingValues,
    onOpenTxn: (Long) -> Unit,
    onOpenDay: (LocalDate) -> Unit,
    onOpenLoans: () -> Unit,
    onOpenAccounts: () -> Unit,
    onTransfer: () -> Unit,
    onOpenBankLoans: () -> Unit,
) {
    val vm = appViewModel { HomeViewModel(it) }
    val recent by vm.recent.collectAsStateWithLifecycle()
    val balance by vm.balance.collectAsStateWithLifecycle()
    val month by vm.thisMonth.collectAsStateWithLifecycle()
    val today by vm.todayTotals.collectAsStateWithLifecycle()
    val budgets by vm.budgets.collectAsStateWithLifecycle()
    val categories by vm.categoriesById.collectAsStateWithLifecycle()
    val loans by vm.loans.collectAsStateWithLifecycle()
    val people by vm.peopleById.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val accountsById by vm.accountsById.collectAsStateWithLifecycle()
    val bankLoans by vm.openBankLoans.collectAsStateWithLifecycle()
    val bankLoansById by vm.bankLoansById.collectAsStateWithLifecycle()
    val todayDate = rememberToday()

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = tabContentPadding(padding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "update") { UpdateBanner() }
        item(key = "balance") {
            // With several accounts: each one's balance, Transfer, and the way to the Accounts screen.
            val several = accounts.size > 1
            SectionCard(stringResource(R.string.common_balance), onClick = if (several) onOpenAccounts else null) {
                Text(
                    balance?.let(::formatVnd) ?: stringResource(R.string.home_set_initial_balance),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (several) {
                    accounts.forEach { b ->
                        MoneyLine(b.account.displayName, b.balance, MaterialTheme.colorScheme.onSurface)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = onTransfer) { Text(stringResource(R.string.accounts_transfer)) }
                        Spacer(Modifier.weight(1f))
                        Text(stringResource(R.string.accounts_see), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        item(key = "today") {
            SectionCard(stringResource(R.string.common_today), onClick = { onOpenDay(todayDate) }) {
                MoneyLine(stringResource(R.string.common_spending), today.expense, ExpenseColor)
                if (today.income > 0) MoneyLine(stringResource(R.string.common_income), today.income, IncomeColor)
                Text(stringResource(R.string.home_see_today), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
            }
        }
        item(key = "month") {
            SectionCard(stringResource(R.string.home_this_month)) {
                MoneyLine(stringResource(R.string.common_income), month.income, IncomeColor)
                MoneyLine(stringResource(R.string.common_spending), month.expense, ExpenseColor)
                HorizontalDivider()
                MoneyLine(stringResource(R.string.home_net), month.income - month.expense, MaterialTheme.colorScheme.onSurface)
            }
        }
        if (budgets.isNotEmpty()) {
            item(key = "budgets") { BudgetCard(budgets) }
        }
        loans?.let { s ->
            item(key = "loans") {
                LoanTotalsCard(s, showNote = false, onClick = onOpenLoans) {
                    Text(stringResource(R.string.home_see_people), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (bankLoans.isNotEmpty()) {
            item(key = "bankloans") { BankLoansHomeCard(bankLoans, todayDate, onClick = onOpenBankLoans) }
        }
        item(key = "recent") { Text(stringResource(R.string.home_recent), style = MaterialTheme.typography.titleMedium) }
        if (recent.isEmpty()) {
            item(key = "empty") { Text(stringResource(R.string.home_empty), style = MaterialTheme.typography.bodyMedium) }
        }
        items(recent, key = { it.id }) { txn ->
            TxnRow(txn, txn.categoryId?.let(categories::get), onClick = { onOpenTxn(txn.id) }, person = txn.personId?.let(people::get), accounts = accountsById, bankLoans = bankLoansById)
            HorizontalDivider()
        }
    }
}

@Composable
private fun BudgetCard(budgets: List<BudgetStatus>) {
    val over = budgets.filter { it.over }
    SectionCard(
        if (over.isEmpty()) {
            stringResource(R.string.home_budgets_this_month)
        } else {
            stringResource(R.string.home_over_budget, over.joinToString { it.category.name })
        },
        container = if (over.isEmpty()) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.errorContainer,
    ) {
        budgets.forEach { b ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Text(b.category.name, Modifier.weight(1f))
                    Text("${formatVnd(b.spent)} / ${formatVnd(b.budget)}", style = MaterialTheme.typography.bodySmall)
                }
                LinearProgressIndicator(
                    progress = { b.ratio.coerceIn(0f, 1f) },
                    color = when {
                        b.over -> MaterialTheme.colorScheme.error
                        b.ratio >= 0.8f -> Color(0xFFF9A825)
                        else -> Color(b.category.color)
                    },
                    drawStopIndicator = {},
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

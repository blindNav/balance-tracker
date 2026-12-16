package app.balancetracker.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.ui.appViewModel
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
fun HomeTab(padding: PaddingValues, onOpenTxn: (Long) -> Unit, onOpenDay: (LocalDate) -> Unit, onOpenLoans: () -> Unit) {
    val vm = appViewModel { HomeViewModel(it) }
    val recent by vm.recent.collectAsStateWithLifecycle()
    val balance by vm.balance.collectAsStateWithLifecycle()
    val month by vm.thisMonth.collectAsStateWithLifecycle()
    val today by vm.todayTotals.collectAsStateWithLifecycle()
    val budgets by vm.budgets.collectAsStateWithLifecycle()
    val categories by vm.categoriesById.collectAsStateWithLifecycle()
    val loans by vm.loans.collectAsStateWithLifecycle()
    val people by vm.peopleById.collectAsStateWithLifecycle()
    val todayDate = rememberToday()

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = tabContentPadding(padding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "update") { UpdateBanner() }
        item(key = "balance") {
            SectionCard("Balance") {
                Text(
                    balance?.let(::formatVnd) ?: "Set your initial balance in Settings",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        item(key = "today") {
            SectionCard("Today", Modifier.clickable { onOpenDay(todayDate) }) {
                MoneyLine("Spending", today.expense, ExpenseColor)
                if (today.income > 0) MoneyLine("Income", today.income, IncomeColor)
                Text("See today's details →", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
            }
        }
        item(key = "month") {
            SectionCard("This month") {
                MoneyLine("Income", month.income, IncomeColor)
                MoneyLine("Spending", month.expense, ExpenseColor)
                HorizontalDivider()
                MoneyLine("Net", month.income - month.expense, MaterialTheme.colorScheme.onSurface)
            }
        }
        if (budgets.isNotEmpty()) {
            item(key = "budgets") { BudgetCard(budgets) }
        }
        loans?.let { s ->
            item(key = "loans") {
                LoanTotalsCard(s, Modifier.clickable(onClick = onOpenLoans), showNote = false) {
                    Text("See people →", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item(key = "recent") { Text("Recent transactions", style = MaterialTheme.typography.titleMedium) }
        if (recent.isEmpty()) {
            item(key = "empty") { Text("No transactions yet. Tap Add to enter one.", style = MaterialTheme.typography.bodyMedium) }
        }
        items(recent, key = { it.id }) { txn ->
            TxnRow(txn, txn.categoryId?.let(categories::get), onClick = { onOpenTxn(txn.id) }, person = txn.personId?.let(people::get))
            HorizontalDivider()
        }
    }
}

@Composable
private fun BudgetCard(budgets: List<BudgetStatus>) {
    val over = budgets.filter { it.over }
    SectionCard(
        if (over.isEmpty()) "Budgets this month" else "Over budget: ${over.joinToString { it.category.name }}",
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

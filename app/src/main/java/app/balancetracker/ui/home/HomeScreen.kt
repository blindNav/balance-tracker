package app.balancetracker.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import app.balancetracker.ui.BudgetStatus
import app.balancetracker.ui.HomeViewModel
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.SectionCard
import app.balancetracker.ui.formatDateTime
import app.balancetracker.ui.formatVnd
import app.balancetracker.ui.settings.UpdateBanner
import app.balancetracker.ui.theme.ExpenseColor
import app.balancetracker.ui.theme.IncomeColor
import java.time.LocalDate

/** Home tab: balance, this month, recent transactions. Scaffold / FAB live in MainScreen. */
@Composable
fun HomeTab(padding: PaddingValues, onOpenTxn: (Long) -> Unit, onOpenDay: (LocalDate) -> Unit) {
    val vm = appViewModel { HomeViewModel(it) }
    val recent by vm.recent.collectAsStateWithLifecycle()
    val balance by vm.balance.collectAsStateWithLifecycle()
    val month by vm.thisMonth.collectAsStateWithLifecycle()
    val today by vm.today.collectAsStateWithLifecycle()
    val budgets by vm.budgets.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = tabContentPadding(padding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { UpdateBanner() }
        item {
            SectionCard("Balance") {
                Text(
                    balance?.let(::formatVnd) ?: "Set your initial balance in Settings",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        item {
            SectionCard("Today", Modifier.clickable { onOpenDay(LocalDate.now()) }) {
                MoneyLine("Spending", today.expense, ExpenseColor)
                if (today.income > 0) MoneyLine("Income", today.income, IncomeColor)
                Text("See today's details →", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            SectionCard("This month") {
                MoneyLine("Income", month.income, IncomeColor)
                MoneyLine("Spending", month.expense, ExpenseColor)
                HorizontalDivider()
                MoneyLine("Net", month.income - month.expense, MaterialTheme.colorScheme.onSurface)
            }
        }
        if (budgets.isNotEmpty()) {
            item { BudgetCard(budgets) }
        }
        item { Text("Recent transactions", style = MaterialTheme.typography.titleMedium) }
        if (recent.isEmpty()) {
            item { Text("No transactions yet. Tap Add to enter one.", style = MaterialTheme.typography.bodyMedium) }
        }
        items(recent, key = { it.id }) { txn ->
            TxnRow(txn, txn.categoryId?.let(categories::get), onClick = { onOpenTxn(txn.id) })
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

/** Side padding + room at the bottom for the FAB. */
fun tabContentPadding(padding: PaddingValues) = PaddingValues(
    start = 16.dp, end = 16.dp,
    top = padding.calculateTopPadding() + 8.dp,
    bottom = padding.calculateBottomPadding() + 88.dp,
)

@Composable
fun MoneyLine(label: String, value: Long, color: Color) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label)
        Text(formatVnd(value), color = color, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun TxnRow(txn: Txn, category: Category?, onClick: () -> Unit) {
    val income = txn.type == TxType.INCOME
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = {
            Box(
                Modifier
                    .size(12.dp)
                    .background(category?.let { Color(it.color) } ?: Color.Gray, CircleShape),
            )
        },
        supportingContent = {
            Column {
                Text(formatDateTime(txn.timestamp))
                if (!txn.note.isNullOrBlank()) Text(txn.note, maxLines = 1)
                if (txn.excluded) Text("Not counted (own transfer)", color = MaterialTheme.colorScheme.outline)
            }
        },
        trailingContent = {
            Text(
                (if (income) "+" else "-") + formatVnd(txn.amount),
                color = if (txn.excluded) MaterialTheme.colorScheme.outline else if (income) IncomeColor else ExpenseColor,
                fontWeight = FontWeight.SemiBold,
            )
        },
    ) { Text(category?.name ?: "No category") }
}

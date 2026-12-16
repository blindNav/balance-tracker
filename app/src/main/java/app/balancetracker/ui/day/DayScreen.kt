package app.balancetracker.ui.day

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.AddFab
import app.balancetracker.ui.components.BackTopBar
import app.balancetracker.ui.components.DatePickerPopup
import app.balancetracker.ui.components.SectionCard
import app.balancetracker.ui.components.UndoDeleteEffect
import app.balancetracker.ui.formatEpochDay
import app.balancetracker.ui.components.MoneyLine
import app.balancetracker.ui.components.TxnRow
import app.balancetracker.ui.rememberToday
import app.balancetracker.ui.components.CategoryBreakdown
import app.balancetracker.ui.components.PeriodPicker
import app.balancetracker.ui.loans.LoanColor
import app.balancetracker.ui.theme.ExpenseColor
import app.balancetracker.ui.theme.IncomeColor
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dayTitleFmt = DateTimeFormatter.ofPattern("EEE dd/MM/yyyy", Locale.ENGLISH)

/** Everything about one day: balance before / after, spending by category, each transaction. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayScreen(
    initialEpochDay: Long,
    onBack: () -> Unit,
    onOpenTxn: (Long) -> Unit,
    onAdd: (LocalDate) -> Unit,
) {
    val vm = appViewModel { DayViewModel(it, initialEpochDay) }
    val date by vm.date.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val people by vm.people.collectAsStateWithLifecycle()
    var pickDate by rememberSaveable { mutableStateOf(false) }
    val today = rememberToday()
    val snackbar = remember { SnackbarHostState() }
    UndoDeleteEffect(snackbar)

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            BackTopBar("Day", onBack) {
                if (date != today) TextButton(onClick = { vm.setDate(today) }) { Text("Today") }
            }
        },
        floatingActionButton = { AddFab("Add transaction", onClick = { onAdd(date) }) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 88.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "picker") {
                PeriodPicker(
                    label = dayTitleFmt.format(date),
                    onPrev = { vm.setDate(date.minusDays(1)) },
                    onNext = { vm.setDate(date.plusDays(1)) },
                    onLabelClick = { pickDate = true },
                )
            }
            if (!state.loaded) {
                item(key = "loading") { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
                return@LazyColumn
            }
            val s = state.summary
            if (s == null) {
                item(key = "before-start") {
                    Text(
                        "Before your starting date" + (state.startEpochDay?.let { " (${formatEpochDay(it)})" } ?: "") +
                            ": these transactions are not counted.",
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
            } else {
                item(key = "summary") {
                    SectionCard("Summary") {
                        MoneyLine("Balance at start of day", s.opening, MaterialTheme.colorScheme.onSurface)
                        MoneyLine("Income", s.income, IncomeColor)
                        MoneyLine("Spending", s.spending, ExpenseColor)
                        if (s.loanNet != 0L) MoneyLine("Lent / debt", s.loanNet, LoanColor)
                        HorizontalDivider()
                        MoneyLine("Balance at end of day", s.closing, MaterialTheme.colorScheme.primary)
                    }
                }
                if (s.spendingByCategory.isNotEmpty()) {
                    item(key = "spending") { CategoryBreakdown("Spending by category", s.spendingByCategory, s.spending, categories, ExpenseColor) }
                }
                if (s.incomeByCategory.isNotEmpty()) {
                    item(key = "income") { CategoryBreakdown("Income by category", s.incomeByCategory, s.income, categories, IncomeColor) }
                }
            }
            item(key = "txn-title") { Text("Transactions (${state.all.size})", style = MaterialTheme.typography.titleMedium) }
            if (state.all.isEmpty()) item(key = "empty") { Text("Nothing on this day.") }
            items(state.all, key = { it.id }) { t ->
                TxnRow(t, t.categoryId?.let(categories::get), onClick = { onOpenTxn(t.id) }, person = t.personId?.let(people::get))
                HorizontalDivider()
            }
        }
    }

    if (pickDate) DatePickerPopup(date, onDismiss = { pickDate = false }, onPick = vm::setDate)
}

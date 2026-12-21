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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.R
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.AddFab
import app.balancetracker.ui.components.BackTopBar
import app.balancetracker.ui.components.DatePickerPopup
import app.balancetracker.ui.components.SectionCard
import app.balancetracker.ui.components.UndoDeleteEffect
import app.balancetracker.ui.formatEpochDay
import app.balancetracker.ui.components.MoneyLine
import app.balancetracker.ui.components.TxnRow
import app.balancetracker.ui.rememberDateFormatter
import app.balancetracker.ui.rememberToday
import app.balancetracker.ui.components.CategoryBreakdown
import app.balancetracker.ui.components.PeriodPicker
import app.balancetracker.ui.loans.LoanColor
import app.balancetracker.ui.theme.ExpenseColor
import app.balancetracker.ui.theme.IncomeColor
import java.time.LocalDate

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
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val bankLoans by vm.bankLoans.collectAsStateWithLifecycle()
    var pickDate by rememberSaveable { mutableStateOf(false) }
    val today = rememberToday()
    val dayTitleFmt = rememberDateFormatter(R.string.fmt_day_title)
    val snackbar = remember { SnackbarHostState() }
    UndoDeleteEffect(snackbar)

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            BackTopBar(stringResource(R.string.day_title), onBack) {
                if (date != today) TextButton(onClick = { vm.setDate(today) }) { Text(stringResource(R.string.common_today)) }
            }
        },
        floatingActionButton = { AddFab(stringResource(R.string.common_add_transaction), onClick = { onAdd(date) }) },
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
                        state.startEpochDay?.let { stringResource(R.string.day_before_start_with_date, formatEpochDay(it)) }
                            ?: stringResource(R.string.day_before_start),
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
            } else {
                item(key = "summary") {
                    SectionCard(stringResource(R.string.day_summary)) {
                        MoneyLine(stringResource(R.string.day_balance_start), s.opening, MaterialTheme.colorScheme.onSurface)
                        MoneyLine(stringResource(R.string.common_income), s.income, IncomeColor)
                        MoneyLine(stringResource(R.string.common_spending), s.spending, ExpenseColor)
                        if (s.loanNet != 0L) MoneyLine(stringResource(R.string.common_lent_debt), s.loanNet, LoanColor)
                        HorizontalDivider()
                        MoneyLine(stringResource(R.string.day_balance_end), s.closing, MaterialTheme.colorScheme.primary)
                    }
                }
                if (s.spendingByCategory.isNotEmpty()) {
                    item(key = "spending") { CategoryBreakdown(stringResource(R.string.stats_spending_by_category), s.spendingByCategory, s.spending, categories, ExpenseColor) }
                }
                if (s.incomeByCategory.isNotEmpty()) {
                    item(key = "income") { CategoryBreakdown(stringResource(R.string.stats_income_by_category), s.incomeByCategory, s.income, categories, IncomeColor) }
                }
            }
            item(key = "txn-title") { Text(stringResource(R.string.day_transactions, state.all.size), style = MaterialTheme.typography.titleMedium) }
            if (state.all.isEmpty()) item(key = "empty") { Text(stringResource(R.string.day_empty)) }
            items(state.all, key = { it.id }) { t ->
                TxnRow(t, t.categoryId?.let(categories::get), onClick = { onOpenTxn(t.id) }, person = t.personId?.let(people::get), accounts = accounts, bankLoans = bankLoans)
                HorizontalDivider()
            }
        }
    }

    if (pickDate) DatePickerPopup(date, onDismiss = { pickDate = false }, onPick = vm::setDate)
}

package app.balancetracker.ui.day

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.ui.DayViewModel
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.BackTopBar
import app.balancetracker.ui.components.SectionCard
import app.balancetracker.ui.components.UndoDeleteEffect
import app.balancetracker.ui.formatEpochDay
import app.balancetracker.ui.home.MoneyLine
import app.balancetracker.ui.home.TxnRow
import app.balancetracker.ui.rememberToday
import app.balancetracker.ui.stats.CategoryBreakdown
import app.balancetracker.ui.stats.PeriodPicker
import app.balancetracker.ui.theme.ExpenseColor
import app.balancetracker.ui.theme.IncomeColor
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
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
    var pickDate by remember { mutableStateOf(false) }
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
        floatingActionButton = {
            ExtendedFloatingActionButton(
                // the button's text is not exposed to accessibility / tests: label it
                modifier = Modifier.semantics { contentDescription = "Add transaction" },
                onClick = { onAdd(date) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Add") },
            )
        },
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
            item {
                PeriodPicker(
                    label = dayTitleFmt.format(date),
                    onPrev = { vm.setDate(date.minusDays(1)) },
                    onNext = { vm.setDate(date.plusDays(1)) },
                    onLabelClick = { pickDate = true },
                )
            }
            if (!state.loaded) {
                item { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
                return@LazyColumn
            }
            val s = state.summary
            if (s == null) {
                item {
                    Text(
                        "Before your starting date" + (state.startEpochDay?.let { " (${formatEpochDay(it)})" } ?: "") +
                            ": these transactions are not counted.",
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
            } else {
                item {
                    SectionCard("Summary") {
                        MoneyLine("Balance at start of day", s.opening, MaterialTheme.colorScheme.onSurface)
                        MoneyLine("Income", s.income, IncomeColor)
                        MoneyLine("Spending", s.spending, ExpenseColor)
                        HorizontalDivider()
                        MoneyLine("Balance at end of day", s.closing, MaterialTheme.colorScheme.primary)
                    }
                }
                if (s.spendingByCategory.isNotEmpty()) {
                    item { CategoryBreakdown("Spending by category", s.spendingByCategory, s.spending, categories, ExpenseColor) }
                }
                if (s.incomeByCategory.isNotEmpty()) {
                    item { CategoryBreakdown("Income by category", s.incomeByCategory, s.income, categories, IncomeColor) }
                }
            }
            item { Text("Transactions (${state.all.size})", style = MaterialTheme.typography.titleMedium) }
            if (state.all.isEmpty()) item { Text("Nothing on this day.") }
            items(state.all, key = { it.id }) { t ->
                TxnRow(t, t.categoryId?.let(categories::get), onClick = { onOpenTxn(t.id) })
                HorizontalDivider()
            }
        }
    }

    if (pickDate) {
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    picker.selectedDateMillis?.let { vm.setDate(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    pickDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancel") } },
        ) { DatePicker(state = picker) }
    }
}

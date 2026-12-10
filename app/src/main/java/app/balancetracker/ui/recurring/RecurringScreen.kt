package app.balancetracker.ui.recurring

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.Recurring
import app.balancetracker.data.db.TxType
import app.balancetracker.data.recurring.RecurringPlanner
import app.balancetracker.data.recurring.monthIndex
import app.balancetracker.data.recurring.monthOf
import app.balancetracker.data.recurring.occurrenceDate
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.BackTopBar
import app.balancetracker.ui.formatVnd
import app.balancetracker.ui.parseAmount
import app.balancetracker.ui.theme.ExpenseColor
import app.balancetracker.ui.theme.IncomeColor
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val dateFmt = DateTimeFormatter.ofPattern("dd/MM/yyyy")

/** Monthly repeating transactions: salary, rent, subscriptions… added automatically on their day. */
@Composable
fun RecurringScreen(onBack: () -> Unit) {
    val vm = appViewModel { RecurringViewModel(it) }
    val items by vm.items.collectAsStateWithLifecycle()
    val cats by vm.categoryMap.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var editing by remember { mutableStateOf<Recurring?>(null) }
    val today = LocalDate.now()

    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); vm.messageShown() }
    }

    Scaffold(
        topBar = { BackTopBar("Repeating transactions", onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                // the button's text is not exposed to accessibility / tests: label it
                modifier = Modifier.semantics { contentDescription = "Add repeating transaction" },
                onClick = {
                    editing = Recurring(
                        amount = 0, type = TxType.EXPENSE, categoryId = null,
                        dayOfMonth = today.dayOfMonth, startMonth = YearMonth.from(today).monthIndex(),
                    )
                },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Add") },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 88.dp,
            ),
        ) {
            item {
                Text(
                    "Added automatically every month on their day (when you open the app on or after it). " +
                        "Deleting one keeps the transactions it already added.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
            if (items.isEmpty()) item { Text("Nothing yet. Add your salary, rent or subscriptions.") }
            items(items, key = { it.id }) { r ->
                val c = r.categoryId?.let(cats::get)
                val income = r.type == TxType.INCOME
                ListItem(
                    modifier = Modifier.clickable { editing = r },
                    leadingContent = { Box(Modifier.size(12.dp).background(c?.let { Color(it.color) } ?: Color.Gray, CircleShape)) },
                    supportingContent = {
                        Column {
                            Text("Every month on day ${r.dayOfMonth}" + (r.note?.let { " · $it" } ?: ""))
                            Text(
                                RecurringPlanner.nextDate(r, today)?.let { "Next: ${dateFmt.format(it)}" } ?: "Paused",
                                color = if (r.active) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.outline,
                            )
                        }
                    },
                    trailingContent = {
                        Column(horizontalAlignment = Alignment.End) {
                            Text((if (income) "+" else "-") + formatVnd(r.amount), color = if (income) IncomeColor else ExpenseColor)
                            Switch(checked = r.active, onCheckedChange = { vm.setActive(r, it) })
                        }
                    },
                ) { Text(c?.name ?: "No category") }
                HorizontalDivider()
            }
        }
    }

    editing?.let { r ->
        val categories by vm.categories.collectAsStateWithLifecycle()
        RecurringDialog(
            draft = r,
            categories = categories,
            onDismiss = { editing = null },
            onSave = { vm.save(it) { editing = null } },
            onDelete = { vm.delete(r) { editing = null } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun RecurringDialog(
    draft: Recurring,
    categories: List<Category>,
    onDismiss: () -> Unit,
    onSave: (Recurring) -> Unit,
    onDelete: () -> Unit,
) {
    val isNew = draft.id == 0L
    var type by remember { mutableStateOf(draft.type) }
    var amountText by remember { mutableStateOf(if (draft.amount > 0) draft.amount.toString() else "") }
    var categoryId by remember { mutableStateOf(draft.categoryId) }
    var note by remember { mutableStateOf(draft.note ?: "") }
    // first date = day of month + start month
    var firstDate by remember { mutableStateOf(occurrenceDate(draft, monthOf(draft.startMonth))) }
    var pickDate by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val amount = parseAmount(amountText)?.takeIf { it > 0 }
    val typeCats = categories.filter { it.type == type && (!it.archived || it.id == categoryId) }
    val valid = amount != null && typeCats.any { it.id == categoryId }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "New repeating transaction" else "Edit repeating transaction") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(TxType.EXPENSE to "Spending", TxType.INCOME to "Income").forEachIndexed { i, (t, label) ->
                        SegmentedButton(
                            selected = type == t,
                            onClick = { type = t },
                            shape = SegmentedButtonDefaults.itemShape(index = i, count = 2),
                        ) { Text(label) }
                    }
                }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { v -> amountText = v.filter(Char::isDigit).take(15) },
                    label = { Text("Amount (VND)") },
                    supportingText = { Text(amount?.let(::formatVnd) ?: "Enter the amount") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    typeCats.forEach { c ->
                        FilterChip(selected = c.id == categoryId, onClick = { categoryId = c.id }, label = { Text(c.name) })
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(200) },
                    label = { Text("Note (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("First time:")
                    OutlinedButton(onClick = { pickDate = true }) { Text(dateFmt.format(firstDate)) }
                }
                Text(
                    "Then every month on day ${firstDate.dayOfMonth}" +
                        if (firstDate.dayOfMonth > 28) " (or the month's last day)" else "",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (!isNew) {
                    TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                val startMonth = YearMonth.from(firstDate).monthIndex()
                val scheduleChanged = isNew || startMonth != draft.startMonth || firstDate.dayOfMonth != draft.dayOfMonth
                onSave(
                    draft.copy(
                        amount = amount ?: return@TextButton,
                        type = type,
                        categoryId = categoryId,
                        note = note.trim().ifEmpty { null },
                        dayOfMonth = firstDate.dayOfMonth,
                        startMonth = startMonth,
                        // a new schedule starts over from the first date (months before it are never added)
                        lastAddedMonth = if (scheduleChanged) {
                            draft.lastAddedMonth?.takeIf { it >= startMonth }
                        } else {
                            draft.lastAddedMonth
                        },
                    ),
                )
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )

    if (pickDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = firstDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { firstDate = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    pickDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancel") } },
        ) { DatePicker(state = state) }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this repeating transaction?") },
            text = { Text("Transactions it already added stay. Future ones will not be added.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

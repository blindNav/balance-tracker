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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.R
import app.balancetracker.data.db.Account
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.MAIN_ACCOUNT_ID
import app.balancetracker.data.db.Recurring
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.selectable
import app.balancetracker.data.recurring.RECURRING_START_MONTHS
import app.balancetracker.data.recurring.RecurringPlanner
import app.balancetracker.data.recurring.monthIndex
import app.balancetracker.data.recurring.monthOf
import app.balancetracker.data.recurring.occurrenceDate
import app.balancetracker.ui.accounts.AccountPicker
import app.balancetracker.ui.accounts.accountName
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.asString
import app.balancetracker.ui.components.AddFab
import app.balancetracker.ui.components.BackTopBar
import app.balancetracker.ui.components.ColorDot
import app.balancetracker.ui.components.ConfirmDeleteDialog
import app.balancetracker.ui.components.DatePickerPopup
import app.balancetracker.ui.components.TxTypeSelector
import app.balancetracker.ui.formatDate
import app.balancetracker.ui.rememberToday
import app.balancetracker.ui.formatVnd
import app.balancetracker.ui.parseAmount
import app.balancetracker.ui.theme.ExpenseColor
import app.balancetracker.ui.theme.IncomeColor
import java.time.YearMonth

/** Monthly repeating transactions: salary, rent, subscriptions… added automatically on their day. */
@Composable
fun RecurringScreen(onBack: () -> Unit) {
    val vm = appViewModel { RecurringViewModel(it) }
    val items by vm.items.collectAsStateWithLifecycle()
    val cats by vm.categoryMap.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val accountMap = remember(accounts) { accounts.associateBy { it.id } }
    val message by vm.message.collectAsStateWithLifecycle()
    val messageText = message?.asString()
    val snackbar = remember { SnackbarHostState() }
    val today = rememberToday()
    // Saved as an id so the dialog survives rotation: null = closed, NEW_ID = new entry.
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    val editing = when (val id = editingId) {
        null -> null
        NEW_ID -> Recurring(
            amount = 0, type = TxType.EXPENSE, categoryId = null,
            dayOfMonth = today.dayOfMonth, startMonth = YearMonth.from(today).monthIndex(),
        )
        else -> items.firstOrNull { it.id == id }
    }

    LaunchedEffect(message) {
        messageText?.let { snackbar.showSnackbar(it); vm.messageShown() }
    }

    Scaffold(
        topBar = { BackTopBar(stringResource(R.string.recurring_title), onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            AddFab(stringResource(R.string.recurring_add), onClick = { editingId = NEW_ID }, text = stringResource(R.string.common_add))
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
                    stringResource(R.string.recurring_intro),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
            if (items.isEmpty()) item { Text(stringResource(R.string.recurring_empty)) }
            items(items, key = { it.id }) { r ->
                val c = r.categoryId?.let(cats::get)
                val categoryName = c?.name ?: stringResource(R.string.common_no_category)
                val income = r.type == TxType.INCOME
                ListItem(
                    modifier = Modifier.clickable { editingId = r.id },
                    leadingContent = { ColorDot(c?.color) },
                    supportingContent = {
                        Column {
                            Text(stringResource(R.string.recurring_every_month, r.dayOfMonth) + (r.note?.let { " · $it" } ?: ""))
                            if (accounts.size > 1) Text(accountName(accountMap, r.accountId), color = MaterialTheme.colorScheme.primary)
                            Text(
                                RecurringPlanner.nextDate(r, today)?.let { stringResource(R.string.recurring_next, formatDate(it)) }
                                    ?: stringResource(R.string.recurring_paused),
                                color = if (r.active) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.outline,
                            )
                        }
                    },
                    trailingContent = {
                        Column(horizontalAlignment = Alignment.End) {
                            val activeDescription = stringResource(R.string.recurring_active_desc, categoryName)
                            Text((if (income) "+" else "-") + formatVnd(r.amount), color = if (income) IncomeColor else ExpenseColor)
                            Switch(
                                checked = r.active,
                                onCheckedChange = { vm.setActive(r, it) },
                                modifier = Modifier.semantics { contentDescription = activeDescription },
                            )
                        }
                    },
                ) { Text(categoryName) }
                HorizontalDivider()
            }
        }
    }

    if (editing != null) {
        val r = editing
        key(editingId) {
            RecurringDialog(
                draft = r,
                categories = categories,
                accounts = accounts,
                onDismiss = { editingId = null },
                onSave = { vm.save(it) { editingId = null } },
                onDelete = { vm.delete(r) { editingId = null } },
            )
        }
    }
}

private const val NEW_ID = 0L

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecurringDialog(
    draft: Recurring,
    categories: List<Category>,
    /** All accounts (archived too). */
    accounts: List<Account>,
    onDismiss: () -> Unit,
    onSave: (Recurring) -> Unit,
    onDelete: () -> Unit,
) {
    val isNew = draft.id == 0L
    // Saved: typing survives rotation.
    var type by rememberSaveable { mutableStateOf(draft.type) }
    var amountText by rememberSaveable { mutableStateOf(if (draft.amount > 0) draft.amount.toString() else "") }
    var categoryId by rememberSaveable { mutableStateOf(draft.categoryId) }
    var note by rememberSaveable { mutableStateOf(draft.note ?: "") }
    var accountId by rememberSaveable { mutableLongStateOf(draft.accountId) }
    val accountChoices = accounts.selectable(draft.accountId)
    // first date = day of month + start month
    var firstDate by rememberSaveable { mutableStateOf(occurrenceDate(draft, monthOf(draft.startMonth))) }
    var pickDate by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    val amount = parseAmount(amountText)?.takeIf { it > 0 }
    val typeCats = categories.filter { it.type == type && (!it.archived || it.id == categoryId) }
    val valid = amount != null && typeCats.any { it.id == categoryId } &&
        (accountId == MAIN_ACCOUNT_ID || accountChoices.any { it.id == accountId }) &&
        YearMonth.from(firstDate).monthIndex() in RECURRING_START_MONTHS

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (isNew) R.string.recurring_new else R.string.recurring_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TxTypeSelector(type, onChange = { type = it })
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { v -> amountText = v.filter(Char::isDigit).take(15) },
                    label = { Text(stringResource(R.string.txn_amount_label)) },
                    supportingText = { Text(amount?.let(::formatVnd) ?: stringResource(R.string.txn_amount_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    typeCats.forEach { c ->
                        FilterChip(selected = c.id == categoryId, onClick = { categoryId = c.id }, label = { Text(c.name) })
                    }
                }
                if (accountChoices.size > 1) {
                    AccountPicker(stringResource(R.string.txn_account), accountChoices, accountId, onSelect = { accountId = it })
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(200) },
                    label = { Text(stringResource(R.string.txn_note_label)) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.recurring_first_time))
                    OutlinedButton(onClick = { pickDate = true }) { Text(formatDate(firstDate)) }
                }
                Text(
                    stringResource(
                        // days 29–31 are missing in some months
                        if (firstDate.dayOfMonth > 28) R.string.recurring_then_every_month_last else R.string.recurring_then_every_month,
                        firstDate.dayOfMonth,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (!isNew) {
                    TextButton(onClick = { confirmDelete = true }) {
                        Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error)
                    }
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
                        accountId = accountId,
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
            }) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )

    if (pickDate) {
        val years = monthOf(RECURRING_START_MONTHS.first).year..monthOf(RECURRING_START_MONTHS.last).year
        DatePickerPopup(firstDate, onDismiss = { pickDate = false }, years = years) { firstDate = it }
    }

    if (confirmDelete) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.recurring_delete_title),
            text = stringResource(R.string.recurring_delete_text),
            onDismiss = { confirmDelete = false },
            onConfirm = onDelete,
        )
    }
}

package app.balancetracker.ui.txn

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.R
import app.balancetracker.data.db.LoanKind
import app.balancetracker.data.db.Person
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.asString
import app.balancetracker.ui.components.BackTopBar
import app.balancetracker.ui.components.ColorDot
import app.balancetracker.ui.components.ConfirmDeleteDialog
import app.balancetracker.ui.components.DatePickerPopup
import app.balancetracker.ui.components.TimePickerPopup
import app.balancetracker.ui.formatDate
import app.balancetracker.ui.formatVnd
import app.balancetracker.ui.loans.PersonDialog
import app.balancetracker.ui.loans.choiceLabel
import app.balancetracker.ui.loans.effect
import app.balancetracker.ui.loans.statusText
import app.balancetracker.ui.parseAmount
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

/** What the form enters: income / spending with a category, or a lent / debt entry with a person. */
private enum class EntryMode(@StringRes val label: Int) {
    EXPENSE(R.string.common_spending),
    INCOME(R.string.common_income),
    LOAN(R.string.common_lent_debt),
}

/**
 * Add a transaction (id == null) or edit / delete an existing one. [presetPersonId] opens a new
 * entry as a lent / debt entry for that person.
 */
@Composable
fun TxnEditScreen(id: Long?, presetDate: LocalDate? = null, presetPersonId: Long? = null, onBack: () -> Unit) {
    val vm = appViewModel { TxnEditViewModel(it, id) }
    val loaded by vm.loaded.collectAsStateWithLifecycle()
    if (!loaded) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    TxnForm(vm, vm.original, presetDate, presetPersonId.takeIf { vm.original == null }, onBack)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TxnForm(vm: TxnEditViewModel, original: Txn?, presetDate: LocalDate?, presetPersonId: Long?, onBack: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val people by vm.people.collectAsStateWithLifecycle()
    val loans by vm.loans.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val messageText = message?.asString()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        messageText?.let {
            snackbar.showSnackbar(it)
            vm.messageShown()
        }
    }

    // Only the first value is used (initial value of the saved fields below): compute it once.
    val startDt = remember {
        original?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it.timestamp), zone) }
            ?: LocalDateTime.now().withSecond(0).withNano(0).let { now -> presetDate?.let { now.with(it) } ?: now }
    }

    var mode by rememberSaveable {
        mutableStateOf(
            when {
                original?.loan != null || presetPersonId != null -> EntryMode.LOAN
                original?.type == TxType.INCOME -> EntryMode.INCOME
                else -> EntryMode.EXPENSE
            },
        )
    }
    var loanKind by rememberSaveable { mutableStateOf(original?.loan ?: LoanKind.LEND) }
    var personId by rememberSaveable { mutableStateOf(original?.personId ?: presetPersonId) }
    var addingPerson by rememberSaveable { mutableStateOf(false) }
    var amountText by rememberSaveable { mutableStateOf(original?.amount?.toString() ?: "") }
    var categoryId by rememberSaveable { mutableStateOf(original?.categoryId) }
    var note by rememberSaveable { mutableStateOf(original?.note ?: "") }
    var excluded by rememberSaveable { mutableStateOf(original?.excluded ?: false) }
    var date by rememberSaveable { mutableStateOf(startDt.toLocalDate()) }
    var time by rememberSaveable { mutableStateOf(startDt.toLocalTime()) }
    var showDate by rememberSaveable { mutableStateOf(false) }
    var showTime by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    val amount = parseAmount(amountText)?.takeIf { it > 0 }
    val isLoan = mode == EntryMode.LOAN
    val type = when (mode) {
        EntryMode.EXPENSE -> TxType.EXPENSE
        EntryMode.INCOME -> TxType.INCOME
        EntryMode.LOAN -> loanKind.type
    }
    val typeCategories = categories.filter { it.type == type }
    val categoryValid = typeCategories.any { it.id == categoryId }
    val person = people.firstOrNull { it.id == personId }
    val canSave = amount != null && if (isLoan) person != null else categoryValid

    fun save() {
        val a = amount ?: return
        val txn = Txn(
            id = original?.id ?: 0,
            amount = a,
            type = type,
            timestamp = LocalDateTime.of(date, time).atZone(zone).toInstant().toEpochMilli(),
            categoryId = if (isLoan) null else categoryId,
            note = note.trim().ifEmpty { null },
            excluded = !isLoan && excluded,
            loan = if (isLoan) loanKind else null,
            personId = if (isLoan) person?.id else null,
        )
        vm.save(txn, onBack)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            BackTopBar(stringResource(if (original == null) R.string.common_add_transaction else R.string.txn_edit_title), onBack) {
                if (original != null) {
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.common_delete))
                    }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                EntryMode.entries.forEachIndexed { i, m ->
                    SegmentedButton(
                        selected = mode == m,
                        onClick = { mode = m },
                        shape = SegmentedButtonDefaults.itemShape(index = i, count = EntryMode.entries.size),
                    ) { Text(stringResource(m.label), maxLines = 1) }
                }
            }

            OutlinedTextField(
                value = amountText,
                onValueChange = { v -> amountText = v.filter(Char::isDigit).take(15) },
                label = { Text(stringResource(R.string.txn_amount_label)) },
                supportingText = { Text(amount?.let(::formatVnd) ?: stringResource(R.string.txn_amount_hint)) },
                // VND amounts nearly always end in thousands: one tap adds "000"
                trailingIcon = {
                    TextButton(
                        enabled = amountText.isNotEmpty() && amountText.length <= 12,
                        onClick = { amountText += "000" },
                    ) { Text("000") }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            if (isLoan) {
                LoanFields(
                    kind = loanKind,
                    onKind = { loanKind = it },
                    people = people,
                    person = person,
                    onPerson = { personId = it },
                    onAddPerson = { addingPerson = true },
                    status = person?.let { p -> loans?.of(p.id)?.statusText() },
                )
            } else {
                Text(stringResource(R.string.txn_category), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    typeCategories.forEach { c ->
                        FilterChip(
                            selected = c.id == categoryId,
                            onClick = { categoryId = c.id },
                            label = { Text(if (c.archived) stringResource(R.string.common_archived_name, c.name) else c.name) },
                            leadingIcon = { ColorDot(c.color, size = 10.dp) },
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { showDate = true }) { Text(formatDate(date)) }
                OutlinedButton(onClick = { showTime = true }) { Text(timeFmt.format(time)) }
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it.take(200) },
                label = { Text(stringResource(R.string.txn_note_label)) },
                modifier = Modifier.fillMaxWidth(),
            )

            // The whole row (text included) toggles the box. Lent / debt entries always count.
            if (!isLoan) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .toggleable(value = excluded, role = Role.Checkbox, onValueChange = { excluded = it }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = excluded, onCheckedChange = null)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(stringResource(R.string.txn_transfer))
                        Text(stringResource(R.string.txn_transfer_hint), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            Button(onClick = ::save, enabled = canSave, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.common_save)) }
            if (amount != null && !canSave) {
                Text(
                    stringResource(if (isLoan) R.string.txn_pick_person else R.string.txn_pick_category),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }

    if (addingPerson) {
        PersonDialog(
            original = null,
            onDismiss = { addingPerson = false },
            onSave = { name, lent, debt ->
                vm.addPerson(name, lent, debt) { id ->
                    personId = id
                    addingPerson = false
                }
            },
        )
    }

    if (showDate) DatePickerPopup(date, onDismiss = { showDate = false }) { date = it }

    if (showTime) TimePickerPopup(time.hour, time.minute, onDismiss = { showTime = false }) { h, m -> time = LocalTime.of(h, m) }

    if (confirmDelete) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.txn_delete_title),
            text = stringResource(R.string.txn_delete_text),
            onDismiss = { confirmDelete = false },
            onConfirm = { vm.delete(onBack) },
        )
    }
}

/** Kind of lent / debt entry and its person. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LoanFields(
    kind: LoanKind,
    onKind: (LoanKind) -> Unit,
    people: List<Person>,
    person: Person?,
    onPerson: (Long) -> Unit,
    onAddPerson: () -> Unit,
    /** What [person] owes / is owed now; null = no person picked. */
    status: String?,
) {
    Text(stringResource(R.string.txn_what_happened), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LoanKind.entries.forEach { k ->
            FilterChip(selected = k == kind, onClick = { onKind(k) }, label = { Text(k.choiceLabel) })
        }
    }
    Text(stringResource(R.string.txn_person), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        people.forEach { p ->
            FilterChip(
                selected = p.id == person?.id,
                onClick = { onPerson(p.id) },
                label = { Text(if (p.archived) stringResource(R.string.common_archived_name, p.name) else p.name) },
            )
        }
        AssistChip(
            onClick = onAddPerson,
            label = { Text(stringResource(R.string.loans_person_new)) },
            leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp)) },
        )
    }
    if (person != null) {
        if (status != null) Text("${person.name}: $status", style = MaterialTheme.typography.bodyMedium)
        Text(kind.effect(person.name), style = MaterialTheme.typography.bodySmall)
    }
}

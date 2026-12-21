package app.balancetracker.ui.txn

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.R
import app.balancetracker.data.db.Account
import app.balancetracker.data.db.LoanKind
import app.balancetracker.data.db.MAIN_ACCOUNT_ID
import app.balancetracker.data.db.Person
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import app.balancetracker.data.db.transferTxn
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.accounts.AccountPicker
import app.balancetracker.ui.accounts.accountName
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

/**
 * What the form enters: income / spending with a category, a lent / debt entry with a person, or a
 * transfer between two accounts (offered with two or more accounts).
 */
private enum class EntryMode(@StringRes val label: Int) {
    EXPENSE(R.string.common_spending),
    INCOME(R.string.common_income),
    LOAN(R.string.common_lent_debt),
    TRANSFER(R.string.txn_mode_transfer),
}

/**
 * Add a transaction (id == null) or edit / delete an existing one. [presetPersonId] opens a new
 * entry as a lent / debt entry for that person, [presetTransfer] as a transfer between accounts.
 */
@Composable
fun TxnEditScreen(
    id: Long?,
    presetDate: LocalDate? = null,
    presetPersonId: Long? = null,
    presetTransfer: Boolean = false,
    onBack: () -> Unit,
    /** A bank loan's row is not edited here: opens its payment (installment number) or its loan (null). */
    onOpenBankLoanRow: (loanId: Long, installmentNo: Int?) -> Unit = { _, _ -> },
) {
    val vm = appViewModel { TxnEditViewModel(it, id) }
    val loaded by vm.loaded.collectAsStateWithLifecycle()
    val bankLoanId = vm.original?.bankLoanId
    if (!loaded || bankLoanId != null) {
        if (bankLoanId != null) LaunchedEffect(bankLoanId) { onOpenBankLoanRow(bankLoanId, vm.original?.installmentNo) }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val isNew = vm.original == null
    TxnForm(vm, vm.original, presetDate, presetPersonId.takeIf { isNew }, presetTransfer && isNew, onBack)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TxnForm(
    vm: TxnEditViewModel,
    original: Txn?,
    presetDate: LocalDate?,
    presetPersonId: Long?,
    presetTransfer: Boolean,
    onBack: () -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val people by vm.people.collectAsStateWithLifecycle()
    val loans by vm.loans.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val accountsById by vm.accountsById.collectAsStateWithLifecycle()
    val accountBalances by vm.accountBalances.collectAsStateWithLifecycle()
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
                original?.isTransfer == true || (original == null && presetTransfer) -> EntryMode.TRANSFER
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
    // a transfer is always excluded; the box is only for an old "not counted" entry
    var excluded by rememberSaveable { mutableStateOf(original?.excluded == true && !original.isTransfer) }
    var accountId by rememberSaveable { mutableLongStateOf(original?.accountId ?: MAIN_ACCOUNT_ID) }
    var toAccountId by rememberSaveable { mutableStateOf(original?.toAccountId) }
    var date by rememberSaveable { mutableStateOf(startDt.toLocalDate()) }
    var time by rememberSaveable { mutableStateOf(startDt.toLocalTime()) }
    var showDate by rememberSaveable { mutableStateOf(false) }
    var showTime by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    val amount = parseAmount(amountText)?.takeIf { it > 0 }
    val isLoan = mode == EntryMode.LOAN
    val isTransfer = mode == EntryMode.TRANSFER
    val type = when (mode) {
        EntryMode.EXPENSE, EntryMode.TRANSFER -> TxType.EXPENSE
        EntryMode.INCOME -> TxType.INCOME
        EntryMode.LOAN -> loanKind.type
    }
    // Transfers and the account pickers appear once there is a second account to pick.
    val multiAccount = accounts.size > 1
    val modes = if (multiAccount || isTransfer) EntryMode.entries else EntryMode.entries - EntryMode.TRANSFER
    // A new transfer starts from the main account to the first other one.
    LaunchedEffect(isTransfer, accounts) {
        if (isTransfer && toAccountId == null) toAccountId = accounts.firstOrNull { it.id != accountId }?.id
    }
    val typeCategories = categories.filter { it.type == type }
    val categoryValid = typeCategories.any { it.id == categoryId }
    val person = people.firstOrNull { it.id == personId }
    // the main account always exists (also while the list is still loading)
    val accountValid = accountId == MAIN_ACCOUNT_ID || accounts.any { it.id == accountId }
    val transferValid = accountValid && toAccountId != accountId && accounts.any { it.id == toAccountId }
    val canSave = amount != null && when (mode) {
        EntryMode.TRANSFER -> transferValid
        EntryMode.LOAN -> person != null && accountValid
        else -> categoryValid && accountValid
    }

    fun save() {
        val a = amount ?: return
        val timestamp = LocalDateTime.of(date, time).atZone(zone).toInstant().toEpochMilli()
        val cleanNote = note.trim().ifEmpty { null }
        val txn = if (isTransfer) {
            transferTxn(original?.id ?: 0, a, timestamp, accountId, toAccountId ?: return, cleanNote)
        } else {
            Txn(
                id = original?.id ?: 0,
                amount = a,
                type = type,
                timestamp = timestamp,
                categoryId = if (isLoan) null else categoryId,
                note = cleanNote,
                excluded = !isLoan && excluded,
                loan = if (isLoan) loanKind else null,
                personId = if (isLoan) person?.id else null,
                accountId = accountId,
            )
        }
        vm.save(txn, onBack)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            val title = when {
                original == null && isTransfer -> R.string.txn_transfer_new_title
                original == null -> R.string.common_add_transaction
                original.isTransfer -> R.string.txn_transfer_edit_title
                else -> R.string.txn_edit_title
            }
            BackTopBar(stringResource(title), onBack) {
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
                // The keyboard must not cover the field being typed in (the note is near the bottom):
                // the scrolling area ends above it and keeps the focused field in view.
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Four choices are narrow: no check mark, and a long label may wrap to a second line;
            // every choice then takes the height of the tallest, so the row stays even.
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                val compact = modes.size > 3
                modes.forEachIndexed { i, m ->
                    SegmentedButton(
                        selected = mode == m,
                        onClick = { mode = m },
                        modifier = Modifier.fillMaxHeight(),
                        shape = SegmentedButtonDefaults.itemShape(index = i, count = modes.size),
                        icon = { if (!compact) SegmentedButtonDefaults.Icon(mode == m) },
                    ) {
                        Text(
                            stringResource(m.label),
                            maxLines = if (compact) 2 else 1,
                            textAlign = TextAlign.Center,
                            style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                        )
                    }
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

            when {
                isTransfer -> TransferFields(
                    accounts = accounts,
                    fromId = accountId,
                    // picking the "to" account as "from" swaps the two
                    onFrom = { new ->
                        if (new == toAccountId) toAccountId = accountId
                        accountId = new
                    },
                    toId = toAccountId,
                    onTo = { toAccountId = it },
                    balances = accountBalances,
                    effect = if (transferValid) {
                        stringResource(
                            R.string.txn_transfer_effect,
                            accountName(accountsById, accountId),
                            accountName(accountsById, toAccountId ?: accountId),
                        )
                    } else {
                        null
                    },
                )
                isLoan -> LoanFields(
                    kind = loanKind,
                    onKind = { loanKind = it },
                    people = people,
                    person = person,
                    onPerson = { personId = it },
                    onAddPerson = { addingPerson = true },
                    status = person?.let { p -> loans?.of(p.id)?.statusText() },
                )
                else -> {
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
            }

            // Which account the money leaves / reaches (only once there is more than one).
            if (!isTransfer && multiAccount) {
                AccountPicker(
                    title = stringResource(R.string.txn_account),
                    accounts = accounts,
                    selectedId = accountId,
                    onSelect = { accountId = it },
                    footer = accountBalances[accountId]?.let { stringResource(R.string.txn_account_balance, formatVnd(it)) },
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { showDate = true }) { Text(formatDate(date)) }
                OutlinedButton(onClick = { showTime = true }) { Text(timeFmt.format(time)) }
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it.take(200) },
                label = { Text(stringResource(R.string.txn_note_label)) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                maxLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )

            // The whole row (text included) toggles the box. Lent / debt entries and transfers always count.
            // With several accounts, Transfer replaces it (still shown to undo an old "not counted" entry).
            if (!isLoan && !isTransfer && (!multiAccount || original?.excluded == true && !original.isTransfer)) {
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
                    stringResource(
                        when {
                            isTransfer || !accountValid -> R.string.txn_pick_accounts
                            isLoan -> R.string.txn_pick_person
                            else -> R.string.txn_pick_category
                        },
                    ),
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

/** The two accounts of a transfer, each with its balance now. */
@Composable
private fun TransferFields(
    accounts: List<Account>,
    fromId: Long,
    onFrom: (Long) -> Unit,
    toId: Long?,
    onTo: (Long) -> Unit,
    /** Account id → balance now. */
    balances: Map<Long, Long>,
    /** What saving does; null while the accounts are not valid. */
    effect: String?,
) {
    AccountPicker(
        title = stringResource(R.string.txn_from_account),
        accounts = accounts,
        selectedId = fromId,
        onSelect = onFrom,
        footer = balances[fromId]?.let { stringResource(R.string.txn_account_balance, formatVnd(it)) },
    )
    AccountPicker(
        title = stringResource(R.string.txn_to_account),
        accounts = accounts.filter { it.id != fromId },
        selectedId = toId,
        onSelect = onTo,
        footer = toId?.let(balances::get)?.let { stringResource(R.string.txn_account_balance, formatVnd(it)) },
    )
    if (effect != null) Text(effect, style = MaterialTheme.typography.bodySmall)
}

package app.balancetracker.ui.bankloans

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.R
import app.balancetracker.data.LoanReceived
import app.balancetracker.data.LoanState
import app.balancetracker.data.db.RepaymentMethod
import app.balancetracker.ui.accounts.AccountPicker
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.asString
import app.balancetracker.ui.components.BackTopBar
import app.balancetracker.ui.components.ColorDot
import app.balancetracker.ui.components.ConfirmDeleteDialog
import app.balancetracker.ui.components.DatePickerPopup
import app.balancetracker.ui.components.MoneyLine
import app.balancetracker.ui.components.SectionCard
import app.balancetracker.ui.components.SwitchRow
import app.balancetracker.ui.formatDate
import app.balancetracker.ui.formatEpochDay
import app.balancetracker.ui.formatVnd
import app.balancetracker.ui.parseAmount
import java.time.LocalDate

/** Which date the date picker is changing. */
private sealed interface DateField {
    data object Start : DateField
    data object FirstDue : DateField
    data class Rate(val index: Int) : DateField
}

/**
 * Add (id == null) or edit a bank loan: its terms, rates, how the money arrived, the account and
 * the interest category, with an estimate of the payments. [onSaved] gets the loan id.
 */
@Composable
fun BankLoanEditScreen(id: Long?, onBack: () -> Unit, onSaved: (Long) -> Unit, onDeleted: () -> Unit) {
    val vm = appViewModel { BankLoanEditViewModel(it, id) }
    if (!vm.loaded) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    BankLoanForm(vm, onBack, onSaved, onDeleted)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BankLoanForm(vm: BankLoanEditViewModel, onBack: () -> Unit, onSaved: (Long) -> Unit, onDeleted: () -> Unit) {
    val original = vm.original
    val categories by vm.categories.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val messageText = message?.asString()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        messageText?.let {
            snackbar.showSnackbar(it)
            vm.messageShown()
        }
    }
    var picking by remember { mutableStateOf<DateField?>(null) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    // The interest category the app offers: an existing one of that name, else added on save.
    val defaultCategoryName = stringResource(R.string.bank_loan_interest_category)
    val defaultCategory = categories.firstOrNull { it.name.equals(defaultCategoryName, ignoreCase = true) }
    LaunchedEffect(defaultCategory) {
        if (vm.categoryId == BankLoanEditViewModel.NEW_CATEGORY && defaultCategory != null) vm.categoryId = defaultCategory.id
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            BackTopBar(stringResource(if (original == null) R.string.bank_loan_new else R.string.bank_loan_edit), onBack) {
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
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = vm.name,
                onValueChange = { vm.name = it.take(60) },
                label = { Text(stringResource(R.string.bank_loan_name)) },
                placeholder = { Text(stringResource(R.string.bank_loan_name_hint)) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = vm.lender,
                onValueChange = { vm.lender = it.take(60) },
                label = { Text(stringResource(R.string.bank_loan_lender)) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            AmountField(vm.amountText, { vm.amountText = it }, stringResource(R.string.bank_loan_amount))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { picking = DateField.Start }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.bank_loan_start, formatEpochDay(vm.startDay)), maxLines = 2)
                }
                OutlinedButton(onClick = { picking = DateField.FirstDue }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.bank_loan_first_due, formatEpochDay(vm.firstDueDay)), maxLines = 2)
                }
            }
            OutlinedTextField(
                value = vm.termText,
                onValueChange = { v -> vm.termText = v.filter(Char::isDigit).take(3) },
                label = { Text(stringResource(R.string.bank_loan_term)) },
                supportingText = { Text(stringResource(R.string.bank_loan_term_hint)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Text(stringResource(R.string.bank_loan_method), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RepaymentMethod.entries.forEach { m ->
                    FilterChip(selected = vm.method == m, onClick = { vm.method = m }, label = { Text(stringResource(m.label)) })
                }
            }
            Text(stringResource(vm.method.hint), style = MaterialTheme.typography.bodySmall)

            RatesSection(vm, onPickDate = { picking = DateField.Rate(it) })
            // a flat rate is a monthly amount: days do not matter
            if (vm.method != RepaymentMethod.FLAT) {
                SwitchRow(
                    title = stringResource(R.string.bank_loan_actual_days),
                    subtitle = stringResource(R.string.bank_loan_actual_days_hint),
                    checked = vm.actualDays,
                    onCheckedChange = { vm.actualDays = it },
                )
            }

            Text(stringResource(R.string.bank_loan_received), style = MaterialTheme.typography.titleSmall)
            Column {
                listOf(
                    Triple(LoanReceived.INTO_ACCOUNT, R.string.received_into_account, R.string.received_into_account_hint),
                    Triple(LoanReceived.TO_SELLER, R.string.received_to_seller, R.string.received_to_seller_hint),
                    Triple(LoanReceived.ALREADY_HAD, R.string.received_already_had, R.string.received_already_had_hint),
                ).forEach { (r, title, hint) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(selected = vm.received == r, role = Role.RadioButton, onClick = { vm.received = r }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = vm.received == r, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(stringResource(title))
                            if (vm.received == r) Text(stringResource(hint), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            if (vm.received == LoanReceived.ALREADY_HAD) {
                AmountField(
                    vm.stillOwedText, { vm.stillOwedText = it }, stringResource(R.string.bank_loan_still_owed),
                    hint = stringResource(R.string.bank_loan_still_owed_hint),
                )
            }

            if (accounts.size > 1) {
                AccountPicker(stringResource(R.string.bank_loan_account), accounts, vm.accountId, onSelect = { vm.accountId = it })
            }

            Text(stringResource(R.string.bank_loan_category), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (defaultCategory == null) {
                    FilterChip(
                        selected = vm.categoryId == BankLoanEditViewModel.NEW_CATEGORY,
                        onClick = { vm.categoryId = BankLoanEditViewModel.NEW_CATEGORY },
                        label = { Text(stringResource(R.string.bank_loan_category_new, defaultCategoryName)) },
                    )
                }
                categories.forEach { c ->
                    FilterChip(
                        selected = vm.categoryId == c.id,
                        onClick = { vm.categoryId = c.id },
                        label = { Text(if (c.archived) stringResource(R.string.common_archived_name, c.name) else c.name) },
                        leadingIcon = { ColorDot(c.color, size = 10.dp) },
                    )
                }
            }

            OutlinedTextField(
                value = vm.note,
                onValueChange = { vm.note = it.take(200) },
                label = { Text(stringResource(R.string.bank_loan_note)) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                maxLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )

            vm.preview?.let { PreviewCard(it) }

            Button(
                onClick = { vm.save(defaultCategoryName, onSaved) },
                enabled = vm.valid,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.common_save)) }
            if (!vm.valid) {
                Text(stringResource(R.string.bank_loan_fill), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            if (original != null) {
                HorizontalDivider()
                OutlinedButton(onClick = { vm.setClosed(!original.closed, onBack) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(if (original.closed) R.string.bank_loan_reopen else R.string.bank_loan_close))
                }
                Text(stringResource(R.string.bank_loan_close_hint), style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    when (val p = picking) {
        null -> Unit
        DateField.Start -> DatePickerPopup(LocalDate.ofEpochDay(vm.startDay), onDismiss = { picking = null }) { vm.changeStart(it.toEpochDay()) }
        DateField.FirstDue -> DatePickerPopup(LocalDate.ofEpochDay(vm.firstDueDay), onDismiss = { picking = null }) { vm.firstDueDay = it.toEpochDay() }
        is DateField.Rate -> {
            val row = vm.rates.getOrNull(p.index)
            if (row == null) {
                picking = null
            } else {
                DatePickerPopup(LocalDate.ofEpochDay(row.fromDay), onDismiss = { picking = null }) { row.fromDay = it.toEpochDay() }
            }
        }
    }

    if (confirmDelete && original != null) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.bank_loan_delete_title, original.name),
            text = pluralStringResource(R.plurals.bank_loan_delete_text, vm.rowCount, vm.rowCount),
            onDismiss = { confirmDelete = false },
            onConfirm = { vm.delete(onDeleted) },
        )
    }
}

/** A VND amount with a "000" button (amounts nearly always end in thousands). */
@Composable
internal fun AmountField(text: String, onChange: (String) -> Unit, label: String, hint: String? = null) {
    val amount = parseAmount(text)
    OutlinedTextField(
        value = text,
        onValueChange = { v -> onChange(v.filter(Char::isDigit).take(15)) },
        label = { Text(label) },
        supportingText = { Text(amount?.let(::formatVnd) ?: hint ?: stringResource(R.string.txn_amount_hint)) },
        trailingIcon = {
            TextButton(enabled = text.isNotEmpty() && text.length <= 12, onClick = { onChange(text + "000") }) { Text("000") }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** The first rate (from the start date) and later rate changes, each with its date. */
@Composable
private fun RatesSection(vm: BankLoanEditViewModel, onPickDate: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.bank_loan_rates_title), style = MaterialTheme.typography.titleSmall)
        vm.rates.forEachIndexed { i, row ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (i > 0) {
                    OutlinedButton(onClick = { onPickDate(i) }) { Text(stringResource(R.string.bank_loan_rate_from, formatEpochDay(row.fromDay))) }
                }
                OutlinedTextField(
                    value = row.text,
                    onValueChange = { v -> row.text = v.filter { it.isDigit() || it == '.' || it == ',' }.take(6) },
                    // a later rate shares its line with its date: short label
                    label = { Text(stringResource(if (i == 0) R.string.bank_loan_rate else R.string.bank_loan_rate_short), maxLines = 1) },
                    placeholder = { Text(stringResource(R.string.bank_loan_rate_hint), maxLines = 1) },
                    isError = row.text.isNotEmpty() && row.bp == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                if (i > 0) {
                    IconButton(onClick = { vm.rates.removeAt(i) }) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.bank_loan_rate_remove))
                    }
                }
            }
        }
        TextButton(onClick = vm::addRateChange) { Text(stringResource(R.string.bank_loan_rate_add)) }
        if (vm.rates.size > 1) Text(stringResource(R.string.bank_loan_rates_note), style = MaterialTheme.typography.bodySmall)
    }
}

/**
 * What the terms give: first and last payment, interest, the last date. For a loan already
 * partly paid (or older than the app): the next payment and the interest still to come.
 */
@Composable
private fun PreviewCard(s: LoanState) {
    val color = MaterialTheme.colorScheme.onSurface
    val partial = s.installments.any { !it.open }
    SectionCard(stringResource(R.string.bank_loan_preview)) {
        val shown = s.installments.filter { it.open }
        val first = shown.firstOrNull()
        val last = shown.lastOrNull()
        if (first != null) {
            MoneyLine(
                stringResource(if (partial) R.string.bank_loan_preview_next else R.string.bank_loan_preview_first) + " (" + formatDate(first.due) + ")",
                first.total,
                color,
            )
        }
        if (last != null && last != first) MoneyLine(stringResource(R.string.bank_loan_preview_last), last.total, color)
        MoneyLine(
            stringResource(if (partial) R.string.bank_loan_preview_interest_left else R.string.bank_loan_preview_interest),
            s.interestToCome,
            MaterialTheme.colorScheme.error,
        )
        s.payoff?.let { Text(stringResource(R.string.bank_loan_preview_payoff) + " " + formatDate(it), style = MaterialTheme.typography.bodySmall) }
    }
}

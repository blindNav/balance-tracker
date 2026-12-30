package app.balancetracker.ui.bankloans

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.balancetracker.AppContainer
import app.balancetracker.R
import app.balancetracker.data.LoanSchedule
import app.balancetracker.data.LoanState
import app.balancetracker.data.db.Account
import app.balancetracker.data.db.BankLoanPart
import app.balancetracker.data.db.Txn
import app.balancetracker.data.db.selectable
import app.balancetracker.ui.accounts.AccountPicker
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.BackTopBar
import app.balancetracker.ui.components.ConfirmDeleteDialog
import app.balancetracker.ui.components.DatePickerPopup
import app.balancetracker.ui.formatDate
import app.balancetracker.ui.formatVnd
import app.balancetracker.ui.parseAmount
import app.balancetracker.ui.whileSubscribed
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Record (or change) the payment of installment [no] of loan [loanId]: filled in from the
 * schedule, or with what was recorded before.
 */
class LoanPaymentViewModel(private val c: AppContainer, private val loanId: Long, val no: Int) : ViewModel() {
    private val repo = c.bankLoansRepo
    private val zone = ZoneId.systemDefault()

    var loaded by mutableStateOf(false)
        private set

    /** The loan with its schedule; null after loading = the loan or installment no longer exists. */
    var state: LoanState? = null
        private set

    /** The rows recorded for this installment when the form opened (empty = a new payment). */
    var existing: List<Txn> = emptyList()
        private set
    var due: LocalDate = LocalDate.now()
        private set

    var dateDay by mutableLongStateOf(LocalDate.now().toEpochDay())
    var accountId by mutableLongStateOf(0)
    var principalText by mutableStateOf("")
    var interestText by mutableStateOf("")
    var feeText by mutableStateOf("")
    var note by mutableStateOf("")

    val accounts: StateFlow<List<Account>> = c.accounts
        .map { list -> list.selectable(accountId) }
        .stateIn(viewModelScope, whileSubscribed, emptyList())

    /** Name of the loan's interest category; null = none. */
    val categoryName: StateFlow<String?> = combine(c.categoriesById, c.bankLoansById) { cats, loans ->
        loans[loanId]?.categoryId?.let(cats::get)?.name
    }.stateIn(viewModelScope, whileSubscribed, null)

    init {
        viewModelScope.launch {
            val s = c.bankLoanStates.first().firstOrNull { it.loan.id == loanId }
            val rows = repo.paymentRows(loanId, no)
            val planned = s?.installments?.firstOrNull { it.no == no }
            if (s != null && (planned != null || rows.isNotEmpty())) {
                state = s
                existing = rows
                due = planned?.due ?: LoanSchedule.dueDate(s.loan, no)
                if (rows.isNotEmpty()) {
                    val first = rows.first()
                    dateDay = Instant.ofEpochMilli(first.timestamp).atZone(zone).toLocalDate().toEpochDay()
                    accountId = first.accountId
                    principalText = rows.amountOf(BankLoanPart.PRINCIPAL)
                    interestText = rows.amountOf(BankLoanPart.INTEREST)
                    feeText = rows.amountOf(BankLoanPart.FEE)
                    note = rows.firstNotNullOfOrNull { it.note } ?: ""
                } else if (planned != null) {
                    accountId = s.loan.accountId
                    principalText = planned.principal.takeIf { it > 0 }?.toString() ?: ""
                    interestText = planned.interest.takeIf { it > 0 }?.toString() ?: ""
                }
            }
            loaded = true
        }
    }

    private fun List<Txn>.amountOf(part: BankLoanPart): String =
        filter { it.loanPart == part }.sumOf { it.amount }.takeIf { it > 0 }?.toString() ?: ""

    val principal: Long get() = parseAmount(principalText) ?: 0
    val interest: Long get() = parseAmount(interestText) ?: 0
    val fee: Long get() = parseAmount(feeText) ?: 0
    val total: Long get() = principal + interest + fee

    private var finishing = false

    fun save(onDone: () -> Unit) {
        val s = state ?: return
        if (finishing || total <= 0) return
        finishing = true
        viewModelScope.launch {
            val date = LocalDate.ofEpochDay(dateDay)
            // a changed payment keeps its time; a new one is "now" today, else midday
            val time = existing.firstOrNull()?.let { Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalTime() }
                ?: if (date == LocalDate.now()) LocalTime.now().withSecond(0).withNano(0) else LocalTime.NOON
            val timestamp = LocalDateTime.of(date, time).atZone(zone).toInstant().toEpochMilli()
            if (repo.recordPayment(s.loan, no, timestamp, accountId, principal, interest, fee, note)) {
                onDone()
            } else {
                finishing = false // the account was deleted meanwhile: the form now asks for another one
            }
        }
    }

    fun delete(onDone: () -> Unit) {
        if (finishing) return
        finishing = true
        viewModelScope.launch {
            repo.deletePayment(loanId, no)
            onDone()
        }
    }
}

/** Principal, interest and fee of one installment, the date and the account it was paid from. */
@Composable
fun LoanPaymentScreen(loanId: Long, no: Int, onBack: () -> Unit) {
    val vm = appViewModel { LoanPaymentViewModel(it, loanId, no) }
    if (!vm.loaded) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val s = vm.state
    if (s == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val categoryName by vm.categoryName.collectAsStateWithLifecycle()
    var showDate by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val isNew = vm.existing.isEmpty()
    val accountOk = accounts.any { it.id == vm.accountId }
    val accountMissing = accounts.isNotEmpty() && !accountOk

    Scaffold(
        topBar = {
            BackTopBar(stringResource(R.string.loan_pay_title, s.loan.name), onBack) {
                if (!isNew) {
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
            Text(
                stringResource(R.string.loan_pay_installment, vm.no, maxOf(s.installments.size, vm.no), formatDate(vm.due)),
                style = MaterialTheme.typography.titleMedium,
            )
            if (isNew) Text(stringResource(R.string.loan_pay_prefilled), style = MaterialTheme.typography.bodySmall)
            AmountField(vm.principalText, { vm.principalText = it }, stringResource(R.string.loan_pay_principal))
            AmountField(vm.interestText, { vm.interestText = it }, stringResource(R.string.loan_pay_interest))
            AmountField(vm.feeText, { vm.feeText = it }, stringResource(R.string.loan_pay_fee), hint = stringResource(R.string.loan_pay_optional))
            Text(stringResource(R.string.loan_pay_total, formatVnd(vm.total)), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                categoryName?.let { stringResource(R.string.loan_pay_effect, it) } ?: stringResource(R.string.loan_pay_effect_no_category),
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(onClick = { showDate = true }) { Text(formatDate(LocalDate.ofEpochDay(vm.dateDay))) }
            if (accounts.size > 1 || accountMissing) {
                AccountPicker(stringResource(R.string.txn_account), accounts, vm.accountId, onSelect = { vm.accountId = it })
            }
            if (accountMissing) {
                Text(stringResource(R.string.loan_pay_account_missing), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            OutlinedTextField(
                value = vm.note,
                onValueChange = { vm.note = it.take(200) },
                label = { Text(stringResource(R.string.txn_note_label)) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                maxLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = { vm.save(onBack) }, enabled = vm.total > 0 && accountOk, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.common_save))
            }
            if (vm.total <= 0) {
                Text(stringResource(R.string.loan_pay_need_amount), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    if (showDate) DatePickerPopup(LocalDate.ofEpochDay(vm.dateDay), onDismiss = { showDate = false }) { vm.dateDay = it.toEpochDay() }

    if (confirmDelete) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.loan_pay_delete_title),
            text = stringResource(R.string.loan_pay_delete_text),
            onDismiss = { confirmDelete = false },
            onConfirm = { vm.delete(onBack) },
        )
    }
}

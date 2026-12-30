package app.balancetracker.ui.bankloans

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.balancetracker.AppContainer
import app.balancetracker.R
import app.balancetracker.data.BankLoansRepository
import app.balancetracker.data.LoanReceived
import app.balancetracker.data.LoanSchedule
import app.balancetracker.data.LoanState
import app.balancetracker.data.backup.BackupCodec
import app.balancetracker.data.db.Account
import app.balancetracker.data.db.BankLoan
import app.balancetracker.data.db.BankLoanPart
import app.balancetracker.data.db.BankLoanRate
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.DayCount
import app.balancetracker.data.db.MAIN_ACCOUNT_ID
import app.balancetracker.data.db.RepaymentMethod
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import app.balancetracker.data.db.selectable
import app.balancetracker.ui.UiText
import app.balancetracker.ui.parseAmount
import app.balancetracker.ui.whileSubscribed
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

/** One yearly rate of the form, from [fromDay] (the first one from the start date). */
class RateRow(fromDay: Long, text: String) {
    var fromDay by mutableLongStateOf(fromDay)
    var text by mutableStateOf(text)
    val bp: Int? get() = LoanSchedule.parseRate(text)
}

/**
 * Add (id == null) or edit a bank loan. The fields live here (they survive rotation with the
 * ViewModel); [preview] works out the schedule as they change.
 */
class BankLoanEditViewModel(private val c: AppContainer, private val id: Long?) : ViewModel() {
    private val repo = c.bankLoansRepo
    private val today = LocalDate.now()

    var loaded by mutableStateOf(id == null)
        private set

    private val _original = MutableStateFlow<BankLoan?>(null)

    /** The loan being edited; null for a new one. */
    val original: BankLoan? get() = _original.value

    /** Rows of the loan when the form opened: the preview counts what was already paid; deleting it deletes them. */
    private var rows: List<Txn> = emptyList()
    var rowCount by mutableIntStateOf(0)
        private set

    var name by mutableStateOf("")
    var lender by mutableStateOf("")
    var amountText by mutableStateOf("")
    var startDay by mutableLongStateOf(today.toEpochDay())
        private set
    var firstDueDay by mutableLongStateOf(today.plusMonths(1).toEpochDay())
    var termText by mutableStateOf("")
    var method by mutableStateOf(RepaymentMethod.EQUAL_PRINCIPAL)
    var actualDays by mutableStateOf(true)
    val rates = mutableStateListOf(RateRow(today.toEpochDay(), ""))
    var received by mutableStateOf(LoanReceived.INTO_ACCOUNT)
    var stillOwedText by mutableStateOf("")
    var accountId by mutableLongStateOf(MAIN_ACCOUNT_ID)

    /** [NEW_CATEGORY] = the interest category the app adds (or finds by name) on save. */
    var categoryId by mutableStateOf<Long?>(NEW_CATEGORY)
    var note by mutableStateOf("")

    /** Expense categories to pick for interest and fees (this loan's own one even when archived). */
    val categories: StateFlow<List<Category>> = combine(c.categories, _original) { list, o ->
        list.filter { it.type == TxType.EXPENSE }.selectable(keepId = o?.categoryId)
    }.stateIn(viewModelScope, whileSubscribed, emptyList())

    val accounts: StateFlow<List<Account>> = combine(c.accounts, _original) { list, o ->
        list.selectable(o?.accountId)
    }.stateIn(viewModelScope, whileSubscribed, emptyList())

    private val _message = MutableStateFlow<UiText?>(null)
    val message: StateFlow<UiText?> = _message.asStateFlow()
    fun messageShown() { _message.value = null }

    init {
        if (id != null) viewModelScope.launch {
            val l = repo.byId(id)
            if (l != null) {
                _original.value = l
                rows = c.db.txnDao().bankLoanRows(id)
                rowCount = rows.size
                name = l.name
                lender = l.lender
                amountText = l.principal.toString()
                startDay = l.startEpochDay
                firstDueDay = l.firstDueEpochDay
                termText = l.termMonths.toString()
                method = l.method
                actualDays = l.dayCount == DayCount.ACTUAL_365
                rates.clear()
                rates += repo.ratesOf(id).map { RateRow(it.fromEpochDay, LoanSchedule.rateText(it.annualRateBp)) }
                    .ifEmpty { listOf(RateRow(l.startEpochDay, "")) }
                received = when {
                    l.openingPrincipal != null -> LoanReceived.ALREADY_HAD
                    rows.any { it.loanPart == BankLoanPart.DISBURSEMENT } -> LoanReceived.INTO_ACCOUNT
                    else -> LoanReceived.TO_SELLER
                }
                stillOwedText = l.openingPrincipal?.toString() ?: ""
                // an account deleted by an older app version: the main one, until another is picked
                accountId = if (c.db.accountDao().exists(l.accountId)) l.accountId else MAIN_ACCOUNT_ID
                categoryId = l.categoryId
                note = l.note ?: ""
            }
            loaded = true
        }
    }

    /** Moves the start date; the first payment keeps its distance of one month when it had it. */
    fun changeStart(day: Long) {
        val oneMonthAfter = LocalDate.ofEpochDay(startDay).plusMonths(1).toEpochDay()
        if (firstDueDay == oneMonthAfter || firstDueDay <= day) firstDueDay = LocalDate.ofEpochDay(day).plusMonths(1).toEpochDay()
        startDay = day
        rates.firstOrNull()?.fromDay = day
    }

    fun addRateChange() {
        val last = rates.lastOrNull()?.fromDay ?: startDay
        rates += RateRow(LocalDate.ofEpochDay(last).plusMonths(12).toEpochDay(), "")
    }

    val amount: Long? get() = parseAmount(amountText)?.takeIf { it > 0 }
    val term: Int? get() = termText.toIntOrNull()?.takeIf { it in 1..BackupCodec.MAX_TERM_MONTHS }
    private val stillOwed: Long? get() = parseAmount(stillOwedText)

    /** The loan as the fields say, or null while something is missing or wrong. */
    private fun build(): Pair<BankLoan, List<Pair<Long, Int>>>? {
        if (name.isBlank()) return null
        val a = amount ?: return null
        val n = term ?: return null
        if (firstDueDay <= startDay) return null
        val r = rates.map { row -> row.fromDay to (row.bp ?: return null) }
        val owed = if (received == LoanReceived.ALREADY_HAD) stillOwed ?: return null else null
        val o = original
        val loan = BankLoan(
            id = o?.id ?: 0,
            name = name.trim(),
            lender = lender.trim(),
            principal = a,
            startEpochDay = startDay,
            termMonths = n,
            method = method,
            dayCount = if (actualDays) DayCount.ACTUAL_365 else DayCount.MONTHLY,
            firstDueEpochDay = firstDueDay,
            openingPrincipal = owed,
            openingEpochDay = if (owed != null) o?.openingEpochDay ?: today.toEpochDay() else null,
            accountId = accountId,
            categoryId = categoryId?.takeIf { it != NEW_CATEGORY },
            closed = o?.closed ?: false,
            note = note.trim().ifEmpty { null },
        )
        return loan to r
    }

    val valid: Boolean by derivedStateOf { build() != null }

    /** The schedule the fields give (with the payments already recorded); null while not valid. */
    val preview: LoanState? by derivedStateOf {
        build()?.let { (loan, r) ->
            val rateRows = r.map { (from, bp) -> BankLoanRate(loanId = loan.id, fromEpochDay = from, annualRateBp = bp) }
            // the money-received row is what the loan's "received" choice adds: leave it out of the maths
            LoanSchedule.of(loan, rateRows, rows.filter { it.loanPart != BankLoanPart.DISBURSEMENT }, today)
        }
    }

    private var saving = false

    /** [newCategoryName] = name of the interest category to add when [categoryId] is [NEW_CATEGORY]. */
    fun save(newCategoryName: String?, onDone: (Long) -> Unit) {
        val (loan, r) = build() ?: return
        if (saving) return
        saving = true
        viewModelScope.launch {
            val newName = if (categoryId == NEW_CATEGORY) newCategoryName else null
            when (val res = repo.save(loan, r, received, newName)) {
                is BankLoansRepository.SaveResult.Saved -> onDone(res.id)
                is BankLoansRepository.SaveResult.NameTaken -> {
                    _message.value = UiText.res(R.string.bank_loan_name_taken, res.name)
                    saving = false
                }
            }
        }
    }

    fun setClosed(closed: Boolean, onDone: () -> Unit) = viewModelScope.launch {
        original?.let { repo.setClosed(it, closed) }
        onDone()
    }

    fun delete(onDone: () -> Unit) = viewModelScope.launch {
        original?.let { repo.delete(it) }
        onDone()
    }

    companion object {
        const val NEW_CATEGORY = -1L
    }
}

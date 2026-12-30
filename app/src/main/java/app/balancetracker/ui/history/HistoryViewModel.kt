package app.balancetracker.ui.history

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.balancetracker.AppContainer
import app.balancetracker.R
import app.balancetracker.data.db.Account
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.Person
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import app.balancetracker.data.db.escapeLike
import app.balancetracker.data.startMillis
import app.balancetracker.ui.whileSubscribed
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

enum class Period(@StringRes val label: Int) {
    ALL(R.string.history_period_all),
    THIS_MONTH(R.string.history_period_this_month),
    LAST_MONTH(R.string.history_period_last_month),
    THIS_YEAR(R.string.history_period_this_year),
}

data class HistoryFilter(
    val text: String = "",
    /** Only income or only spending (no lent / debt entries); null = any. */
    val type: TxType? = null,
    /** Only lent / debt entries. */
    val loans: Boolean = false,
    val categoryId: Long? = null,
    /** Entries of one account (transfers to it too); null = any. */
    val accountId: Long? = null,
    val period: Period = Period.ALL,
) {
    /**
     * Without an account or category that no longer exists (deleted, or replaced by a restore): the
     * screen has no chip to turn it off. With one account there is no account filter at all.
     */
    fun onlyExisting(accountIds: Set<Long>, categoryIds: Set<Long>): HistoryFilter = copy(
        accountId = accountId?.takeIf { accountIds.size > 1 && it in accountIds },
        categoryId = categoryId?.takeIf { it in categoryIds },
    )
}

data class HistoryResult(
    /** The newest matches, at most [HistoryViewModel.LIMIT]. */
    val items: List<Txn>,
    /** How many transactions match, including the ones not in [items]. */
    val count: Int,
    /** Totals of every match; own transfers (excluded) and rows before the start date are not counted. */
    val spending: Long,
    val income: Long,
) {
    /** More matches exist than [items] shows. */
    val limited: Boolean get() = count > items.size
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class HistoryViewModel(c: AppContainer) : ViewModel() {
    private val dao = c.db.txnDao()
    private val _filter = MutableStateFlow(HistoryFilter())
    val filter: StateFlow<HistoryFilter> = _filter.asStateFlow()

    /** Applied to the current filter, so two quick taps never undo each other. */
    fun update(transform: (HistoryFilter) -> HistoryFilter) = _filter.update(transform)

    init {
        // both lists emit only once they are loaded, so a valid choice is never cleared
        viewModelScope.launch {
            combine(c.accounts, c.categories) { a, cats -> a.map { it.id }.toSet() to cats.map { it.id }.toSet() }
                .collect { (accountIds, categoryIds) -> update { it.onlyExisting(accountIds, categoryIds) } }
        }
    }

    // The date is an input too: "This month" must move on when the month changes while the app is open.
    val result: StateFlow<HistoryResult?> = combine(_filter.debounce(150), c.today.date, c.balanceStart, ::Triple)
        .flatMapLatest { (f, today, start) ->
            val (from, to) = range(f.period, today)
            val countedFrom = start.countedFrom(Long.MIN_VALUE, ZoneId.systemDefault())
            val typed = f.text.trim()
            val digits = typed.filter(Char::isDigit).takeIf { it.length >= 2 && typed.all { ch -> ch.isDigit() || ch == '.' || ch == ',' } } ?: ""
            val text = if (digits.isNotEmpty()) "" else escapeLike(typed)
            combine(
                dao.search(text, digits, f.type, f.loans, f.categoryId, f.accountId, from, to, LIMIT),
                dao.searchTotals(text, digits, f.type, f.loans, f.categoryId, f.accountId, from, to, countedFrom),
            ) { rows, all -> HistoryResult(rows, all.rowCount, spending = all.expense, income = all.income) }
        }
        .stateIn(viewModelScope, whileSubscribed, null)

    val categories: StateFlow<List<Category>> = c.categories.stateIn(viewModelScope, whileSubscribed, emptyList())

    val categoriesById: StateFlow<Map<Long, Category>> = c.categoriesById.stateIn(viewModelScope, whileSubscribed, emptyMap())

    val peopleById: StateFlow<Map<Long, Person>> = c.peopleById.stateIn(viewModelScope, whileSubscribed, emptyMap())

    /** All accounts (archived too), active ones first. */
    val accounts: StateFlow<List<Account>> = c.accounts.stateIn(viewModelScope, whileSubscribed, emptyList())

    val accountsById: StateFlow<Map<Long, Account>> = c.accountsById.stateIn(viewModelScope, whileSubscribed, emptyMap())

    /** Bank loans by id: a loan's rows show its name. */
    val bankLoansById: StateFlow<Map<Long, app.balancetracker.data.db.BankLoan>> = c.bankLoansById.stateIn(viewModelScope, whileSubscribed, emptyMap())

    private fun range(p: Period, today: LocalDate): Pair<Long, Long> {
        val zone = ZoneId.systemDefault()
        fun ms(d: LocalDate) = d.startMillis(zone)
        val month = today.withDayOfMonth(1)
        return when (p) {
            Period.ALL -> Long.MIN_VALUE to Long.MAX_VALUE
            Period.THIS_MONTH -> ms(month) to ms(month.plusMonths(1))
            Period.LAST_MONTH -> ms(month.minusMonths(1)) to ms(month)
            Period.THIS_YEAR -> ms(month.withDayOfYear(1)) to ms(month.withDayOfYear(1).plusYears(1))
        }
    }

    companion object {
        const val LIMIT = 500
    }
}

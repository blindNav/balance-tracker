package app.balancetracker.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.balancetracker.AppContainer
import app.balancetracker.data.AccountBalance
import app.balancetracker.data.BalanceStart
import app.balancetracker.data.LoanState
import app.balancetracker.data.LoanSummary
import app.balancetracker.data.db.Account
import app.balancetracker.data.db.BankLoan
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.Person
import app.balancetracker.data.db.Totals
import app.balancetracker.data.db.Txn
import app.balancetracker.data.db.TxnDao
import app.balancetracker.data.startMillis
import app.balancetracker.ui.whileSubscribed
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val txnDao: TxnDao,
    /** All categories, archived ones included. */
    categories: Flow<List<Category>>,
    /** Starting balance of all accounts and the start date. */
    balanceStart: Flow<BalanceStart>,
    /** Today's date. It changes at midnight, so "Today" and "This month" follow the calendar while the app stays open. */
    dates: Flow<LocalDate>,
    loans: Flow<LoanSummary>,
    people: Flow<Map<Long, Person>>,
    accountBalances: Flow<List<AccountBalance>> = flowOf(emptyList()),
    accountMap: Flow<Map<Long, Account>> = flowOf(emptyMap()),
    bankLoanStates: Flow<List<LoanState>> = flowOf(emptyList()),
    bankLoanMap: Flow<Map<Long, BankLoan>> = flowOf(emptyMap()),
) : ViewModel() {
    constructor(c: AppContainer) : this(
        c.db.txnDao(), c.categories, c.balanceStart, c.today.date, c.loans, c.peopleById, c.accountBalances, c.accountsById,
        c.bankLoanStates, c.bankLoansById,
    )

    /** Bank loans not closed, with their schedules (the Home card shows when there is one). */
    val openBankLoans: StateFlow<List<LoanState>> = bankLoanStates
        .map { list -> list.filter { !it.loan.closed } }
        .stateIn(viewModelScope, whileSubscribed, emptyList())

    /** Every bank loan by id: a loan's rows show its name. */
    val bankLoansById: StateFlow<Map<Long, BankLoan>> = bankLoanMap.stateIn(viewModelScope, whileSubscribed, emptyMap())

    /** Total lent / total debt; null while loading. */
    val loans: StateFlow<LoanSummary?> = loans.stateIn(viewModelScope, whileSubscribed, null)

    val peopleById: StateFlow<Map<Long, Person>> = people.stateIn(viewModelScope, whileSubscribed, emptyMap())

    val recent: StateFlow<List<Txn>> = txnDao.observeRecent(200).stateIn(viewModelScope, whileSubscribed, emptyList())

    /**
     * Accounts to list under the balance: the active ones, and archived ones that still hold money
     * (so the lines add up to the balance). Shown only when there is more than one.
     */
    val accounts: StateFlow<List<AccountBalance>> = accountBalances
        .map { list -> list.filter { !it.account.archived || it.balance != 0L } }
        .stateIn(viewModelScope, whileSubscribed, emptyList())

    /** Every account by id: rows name their account when there is more than one. */
    val accountsById: StateFlow<Map<Long, Account>> = accountMap.stateIn(viewModelScope, whileSubscribed, emptyMap())

    /** Initial balance of all accounts + every non-excluded transaction since the initial-balance date (lent / debt entries included). */
    val balance: StateFlow<Long?> = balanceStart
        .flatMapLatest { s -> txnDao.observeNetSince(s.startMillis(ZoneId.systemDefault())).map { net -> s.initialBalance?.plus(net) } }
        .stateIn(viewModelScope, whileSubscribed, null)

    /** Income / spending of today. */
    val todayTotals: StateFlow<Totals> = dates
        .flatMapLatest { d ->
            val zone = ZoneId.systemDefault()
            txnDao.observeTotals(d.startMillis(zone), d.plusDays(1).startMillis(zone))
        }
        .stateIn(viewModelScope, whileSubscribed, Totals(0, 0))

    /** First day of the current calendar month. */
    private val monthStart: Flow<LocalDate> = dates.map { it.withDayOfMonth(1) }.distinctUntilChanged()

    /** Income / spending of the current calendar month. */
    val thisMonth: StateFlow<Totals> = monthStart
        .flatMapLatest { first ->
            val zone = ZoneId.systemDefault()
            txnDao.observeTotals(first.startMillis(zone), first.plusMonths(1).startMillis(zone))
        }
        .stateIn(viewModelScope, whileSubscribed, Totals(0, 0))

    val categoriesById: StateFlow<Map<Long, Category>> = categories
        .map { list -> list.associateBy { it.id } }
        .stateIn(viewModelScope, whileSubscribed, emptyMap())

    /** Categories with a monthly budget and what was spent on them this month. */
    val budgets: StateFlow<List<BudgetStatus>> = monthStart
        .flatMapLatest { first ->
            val zone = ZoneId.systemDefault()
            val spent = txnDao.observeSpendingByCategory(first.startMillis(zone), first.plusMonths(1).startMillis(zone))
            combine(categories, spent) { cats, totals ->
                val byId = totals.associate { it.categoryId to it.total }
                cats.filter { !it.archived && it.monthlyBudget != null }
                    .map { BudgetStatus(it, byId[it.id] ?: 0) }
                    .sortedByDescending { it.ratio }
            }
        }
        .stateIn(viewModelScope, whileSubscribed, emptyList())
}

/** Spending against a category's monthly budget. */
data class BudgetStatus(val category: Category, val spent: Long) {
    val budget: Long get() = category.monthlyBudget ?: 0
    val ratio: Float get() = if (budget > 0) spent.toFloat() / budget else 0f
    val over: Boolean get() = spent > budget
}

package app.balancetracker.ui.day

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.balancetracker.AppContainer
import app.balancetracker.data.BalanceStart
import app.balancetracker.data.db.Account
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.Person
import app.balancetracker.data.db.Txn
import app.balancetracker.data.startMillis
import app.balancetracker.data.stats.DaySummary
import app.balancetracker.data.stats.StatsRange
import app.balancetracker.data.stats.StatsRepository
import app.balancetracker.data.stats.calculator
import app.balancetracker.ui.whileSubscribed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.ZoneId

/** One day: what was spent / received, balance before and after. Reads only that day's rows. */
@OptIn(ExperimentalCoroutinesApi::class)
class DayViewModel(
    private val stats: StatsRepository,
    balanceStart: Flow<BalanceStart>,
    categoriesById: Flow<Map<Long, Category>>,
    peopleById: Flow<Map<Long, Person>>,
    initialEpochDay: Long,
    accountsById: Flow<Map<Long, Account>> = kotlinx.coroutines.flow.flowOf(emptyMap()),
    bankLoansById: Flow<Map<Long, app.balancetracker.data.db.BankLoan>> = kotlinx.coroutines.flow.flowOf(emptyMap()),
) : ViewModel() {
    constructor(c: AppContainer, initialEpochDay: Long) :
        this(c.stats, c.balanceStart, c.categoriesById, c.peopleById, initialEpochDay, c.accountsById, c.bankLoansById)

    private val _date = MutableStateFlow(LocalDate.ofEpochDay(initialEpochDay))
    val date: StateFlow<LocalDate> = _date.asStateFlow()

    fun setDate(d: LocalDate) { _date.value = d }

    data class DayState(
        val loaded: Boolean,
        /** null before the starting date or without an initial balance. */
        val summary: DaySummary?,
        /** Every transaction of the day, including own transfers (not counted). */
        val all: List<Txn>,
        val startEpochDay: Long?,
    )

    val state: StateFlow<DayState> = combine(balanceStart, _date, ::Pair)
        .flatMapLatest { (s, d) ->
            val zone = ZoneId.systemDefault()
            val calc = s.calculator(zone)
            // Not clamped to the start date: days before it still list their (uncounted) rows.
            val range = StatsRange(s.startMillis(zone), d.startMillis(zone), d.plusDays(1).startMillis(zone))
            stats.observe(range).map { p -> DayState(true, calc?.day(d, p), p.rows, s.epochDay) }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, whileSubscribed, DayState(false, null, emptyList(), null))

    val categories: StateFlow<Map<Long, Category>> = categoriesById.stateIn(viewModelScope, whileSubscribed, emptyMap())

    val people: StateFlow<Map<Long, Person>> = peopleById.stateIn(viewModelScope, whileSubscribed, emptyMap())

    val accounts: StateFlow<Map<Long, Account>> = accountsById.stateIn(viewModelScope, whileSubscribed, emptyMap())

    /** Bank loans by id: a loan's rows show its name. */
    val bankLoans: StateFlow<Map<Long, app.balancetracker.data.db.BankLoan>> = bankLoansById.stateIn(viewModelScope, whileSubscribed, emptyMap())
}

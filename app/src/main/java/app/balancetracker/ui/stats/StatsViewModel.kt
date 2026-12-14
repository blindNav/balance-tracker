package app.balancetracker.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.balancetracker.AppContainer
import app.balancetracker.data.BalanceStart
import app.balancetracker.data.db.Category
import app.balancetracker.data.stats.BalanceCalculator
import app.balancetracker.data.stats.MonthSummary
import app.balancetracker.data.stats.StatsRepository
import app.balancetracker.data.stats.YearSummary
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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * Month and Year sheets, computed with [BalanceCalculator] like the Excel file. Each reads only
 * its own period's rows plus one SQL sum for the opening balance.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModel(
    private val stats: StatsRepository,
    balanceStart: Flow<BalanceStart>,
    categoriesById: Flow<Map<Long, Category>>,
) : ViewModel() {
    constructor(c: AppContainer) : this(c.stats, c.settingsStore.balanceStart, c.categoriesById)

    /** null = no initial balance. Changes only when the initial balance or its date change. */
    private val calc: Flow<BalanceCalculator?> = balanceStart.map { it.calculator(ZoneId.systemDefault()) }

    val startEpochDay: StateFlow<Long?> = balanceStart
        .map { it.epochDay }
        .stateIn(viewModelScope, whileSubscribed, null)

    private val _month = MutableStateFlow(YearMonth.now())
    val selectedMonth: StateFlow<YearMonth> = _month.asStateFlow()

    private val _year = MutableStateFlow(LocalDate.now().year)
    val selectedYear: StateFlow<Int> = _year.asStateFlow()

    fun setMonth(m: YearMonth) { _month.value = m }
    fun setYear(y: Int) { _year.value = y }

    /** Loaded = false until the first calculation is ready. */
    data class MonthState(val loaded: Boolean, val summary: MonthSummary?)
    data class YearState(val loaded: Boolean, val summary: YearSummary?)

    val month: StateFlow<MonthState> = combine(calc, _month, ::Pair)
        .flatMapLatest { (calc, m) ->
            if (calc == null) flowOf(MonthState(true, null))
            else stats.observe(calc.monthRange(m)).map { MonthState(true, calc.month(m, it)) }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, whileSubscribed, MonthState(false, null))

    val year: StateFlow<YearState> = combine(calc, _year, ::Pair)
        .flatMapLatest { (calc, y) ->
            if (calc == null) flowOf(YearState(true, null))
            else stats.observe(calc.yearRange(y)).map { YearState(true, calc.year(y, it)) }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, whileSubscribed, YearState(false, null))

    val categories: StateFlow<Map<Long, Category>> = categoriesById.stateIn(viewModelScope, whileSubscribed, emptyMap())
}

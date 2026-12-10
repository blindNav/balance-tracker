package app.balancetracker.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.balancetracker.AppContainer
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import app.balancetracker.ui.whileSubscribed
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.ZoneId

enum class Period(val label: String) { ALL("All time"), THIS_MONTH("This month"), LAST_MONTH("Last month"), THIS_YEAR("This year") }

data class HistoryFilter(
    val text: String = "",
    val type: TxType? = null,
    val categoryId: Long? = null,
    val period: Period = Period.ALL,
)

data class HistoryResult(val items: List<Txn>, val limited: Boolean) {
    /** Totals of the shown rows; own transfers (excluded) are not counted. */
    val spending: Long get() = items.filter { !it.excluded && it.type == TxType.EXPENSE }.sumOf { it.amount }
    val income: Long get() = items.filter { !it.excluded && it.type == TxType.INCOME }.sumOf { it.amount }
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class HistoryViewModel(c: AppContainer) : ViewModel() {
    private val dao = c.db.txnDao()
    private val _filter = MutableStateFlow(HistoryFilter())
    val filter: StateFlow<HistoryFilter> = _filter.asStateFlow()

    fun update(f: HistoryFilter) { _filter.value = f }

    val result: StateFlow<HistoryResult?> = _filter
        .debounce(150)
        .flatMapLatest { f ->
            val (from, to) = range(f.period)
            val text = f.text.trim()
            val digits = text.filter(Char::isDigit).takeIf { it.length >= 2 && text.all { ch -> ch.isDigit() || ch == '.' || ch == ',' } } ?: ""
            dao.search(if (digits.isNotEmpty()) "" else text, digits, f.type, f.categoryId, from, to, LIMIT + 1)
                .map { rows -> HistoryResult(rows.take(LIMIT), rows.size > LIMIT) }
        }
        .stateIn(viewModelScope, whileSubscribed, null)

    val categories: StateFlow<List<Category>> = c.db.categoryDao().observeAll()
        .stateIn(viewModelScope, whileSubscribed, emptyList())

    private fun range(p: Period): Pair<Long, Long> {
        val zone = ZoneId.systemDefault()
        fun ms(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
        val month = LocalDate.now().withDayOfMonth(1)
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

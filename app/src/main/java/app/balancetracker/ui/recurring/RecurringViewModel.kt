package app.balancetracker.ui.recurring

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.balancetracker.AppContainer
import app.balancetracker.R
import app.balancetracker.data.db.Account
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.Recurring
import app.balancetracker.ui.UiText
import app.balancetracker.ui.whileSubscribed
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import app.balancetracker.data.recurring.monthIndex
import app.balancetracker.data.recurring.occurrenceDate
import java.time.LocalDate
import java.time.YearMonth

class RecurringViewModel(private val c: AppContainer) : ViewModel() {
    private val dao = c.db.recurringDao()

    val items: StateFlow<List<Recurring>> = dao.observeAll().stateIn(viewModelScope, whileSubscribed, emptyList())

    val categories: StateFlow<List<Category>> = c.categories.stateIn(viewModelScope, whileSubscribed, emptyList())

    val categoryMap: StateFlow<Map<Long, Category>> = c.categoriesById.stateIn(viewModelScope, whileSubscribed, emptyMap())

    /** All accounts (archived too): the form offers the active ones plus the entry's own. */
    val accounts: StateFlow<List<Account>> = c.accounts.stateIn(viewModelScope, whileSubscribed, emptyList())

    /** A snackbar message, turned into words on screen (UiText.asString). */
    private val _message = MutableStateFlow<UiText?>(null)
    val message: StateFlow<UiText?> = _message.asStateFlow()
    fun messageShown() { _message.value = null }

    /** Saves, then adds anything already due (e.g. a first date in the past). */
    fun save(r: Recurring, onDone: () -> Unit) = viewModelScope.launch {
        if (r.id == 0L) dao.insert(r) else dao.update(r)
        val added = c.applyRecurringNow()
        if (added > 0) _message.value = UiText.plural(R.plurals.recurring_added_due, added)
        onDone()
    }

    /** Resuming does not back-fill the months it was paused: only dates from today on are added. */
    fun setActive(r: Recurring, active: Boolean) = viewModelScope.launch {
        if (!active) {
            dao.update(r.copy(active = false))
            return@launch
        }
        val today = LocalDate.now()
        val cur = YearMonth.from(today)
        val skipTo = if (occurrenceDate(r, cur).isBefore(today)) cur.monthIndex() else cur.monthIndex() - 1
        val last = maxOf(r.lastAddedMonth ?: (r.startMonth - 1), skipTo)
        dao.update(r.copy(active = true, lastAddedMonth = last))
        c.applyRecurringNow()
    }

    /** Deletes the rule only; transactions it already added stay. */
    fun delete(r: Recurring, onDone: () -> Unit) = viewModelScope.launch {
        dao.delete(r)
        onDone()
    }
}

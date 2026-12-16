package app.balancetracker.ui.categories

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import app.balancetracker.AppContainer
import app.balancetracker.R
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.TxType
import app.balancetracker.ui.UiText
import app.balancetracker.ui.whileSubscribed
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class CategoriesViewModel(private val c: AppContainer) : ViewModel() {
    private val dao = c.db.categoryDao()

    /** All categories, archived ones included (shown greyed). */
    val categories: StateFlow<List<Category>> = c.categories.stateIn(viewModelScope, whileSubscribed, emptyList())

    /** A snackbar message, turned into words on screen (UiText.asString). */
    private val _message = MutableStateFlow<UiText?>(null)
    val message: StateFlow<UiText?> = _message.asStateFlow()
    fun messageShown() { _message.value = null }

    /** Adds ([existing] == null) or updates a category. Returns false (with a message) if the name is taken. */
    fun save(existing: Category?, type: TxType, name: String, color: Long, budget: Long?, onDone: () -> Unit) =
        viewModelScope.launch {
            val clean = name.trim()
            if (clean.isEmpty()) return@launch
            if (dao.countSameName(type, clean, existing?.id ?: -1) > 0) {
                _message.value = UiText.res(R.string.categories_name_taken, clean)
                return@launch
            }
            val b = budget?.takeIf { type == TxType.EXPENSE && it > 0 }
            if (existing == null) {
                dao.insert(Category(name = clean, type = type, color = color, sortOrder = dao.maxSortOrder(type) + 1, monthlyBudget = b))
            } else {
                dao.update(existing.copy(name = clean, color = color, monthlyBudget = b))
            }
            onDone()
        }

    fun setArchived(cat: Category, archived: Boolean) = viewModelScope.launch { dao.update(cat.copy(archived = archived)) }

    /** Swap with the neighbour above (-1) or below (+1) in the same type. */
    fun move(cat: Category, direction: Int) = viewModelScope.launch {
        val list = categories.value.filter { it.type == cat.type }.sortedWith(compareBy({ it.sortOrder }, { it.name }))
        val i = list.indexOfFirst { it.id == cat.id }
        val j = i + direction
        if (i < 0 || j !in list.indices) return@launch
        c.db.withTransaction {
            // renumber so equal sortOrders can't block a swap
            list.toMutableList().apply { add(j, removeAt(i)) }.forEachIndexed { n, item ->
                if (item.sortOrder != n) dao.update(item.copy(sortOrder = n))
            }
        }
    }

    /** Only unused categories can be deleted; used ones should be archived. */
    fun delete(cat: Category, onDone: () -> Unit) = viewModelScope.launch {
        if (dao.usage(cat.id) > 0) {
            _message.value = UiText.res(R.string.categories_in_use, cat.name)
            return@launch
        }
        dao.delete(cat)
        onDone()
    }

}

package app.balancetracker.ui.txn

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.balancetracker.AppContainer
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.Txn
import app.balancetracker.data.db.selectable
import app.balancetracker.ui.whileSubscribed
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Add (id == null) or edit one transaction. */
class TxnEditViewModel(private val c: AppContainer, private val id: Long?) : ViewModel() {
    private val dao = c.db.txnDao()

    private val _original = MutableStateFlow<Txn?>(null)

    /** The transaction being edited; null for a new one. */
    val original: Txn? get() = _original.value

    /**
     * Categories to pick from: the active ones, plus this transaction's own category when it was
     * archived later (so an old entry can be edited without moving it to another category).
     */
    val categories: StateFlow<List<Category>> = combine(c.categories, _original) { list, o ->
        list.selectable(keepId = o?.categoryId)
    }.stateIn(viewModelScope, whileSubscribed, emptyList())

    /** false while loading an existing transaction; for a new one it is ready at once. */
    private val _loaded = MutableStateFlow(id == null)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    init {
        if (id != null) viewModelScope.launch {
            _original.value = dao.byId(id)
            _loaded.value = true
        }
    }

    /** Set by the first save / delete; a second tap before the screen closes is ignored (no double insert or back). */
    private var finishing = false

    fun save(txn: Txn, onDone: () -> Unit) {
        if (finishing) return
        finishing = true
        viewModelScope.launch {
            if (txn.id == 0L) dao.insert(txn) else dao.update(txn)
            onDone()
        }
    }

    /** The screen the user returns to offers "Undo" (UndoDeleteEffect). */
    fun delete(onDone: () -> Unit) {
        if (finishing) return
        finishing = true
        viewModelScope.launch {
            original?.let { c.deleteWithUndo(it) }
            onDone()
        }
    }
}

package app.balancetracker.ui.txn

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.balancetracker.AppContainer
import app.balancetracker.R
import app.balancetracker.data.LoanSummary
import app.balancetracker.data.PeopleRepository
import app.balancetracker.data.db.Account
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.Person
import app.balancetracker.data.db.Txn
import app.balancetracker.data.db.selectable
import app.balancetracker.ui.UiText
import app.balancetracker.ui.whileSubscribed
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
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

    /** People to pick for a lent / debt entry: the active ones, plus this entry's own person when archived. */
    val people: StateFlow<List<Person>> = combine(c.people, _original) { list, o ->
        list.selectable(keepId = o?.personId)
    }.stateIn(viewModelScope, whileSubscribed, emptyList())

    /** Accounts to pick from: the active ones, plus this entry's own accounts when archived. */
    val accounts: StateFlow<List<Account>> = combine(c.accounts, _original) { list, o ->
        list.selectable(o?.accountId, o?.toAccountId)
    }.stateIn(viewModelScope, whileSubscribed, emptyList())

    /** Every account by id (archived too): names of the accounts a transfer names. */
    val accountsById: StateFlow<Map<Long, Account>> = c.accountsById.stateIn(viewModelScope, whileSubscribed, emptyMap())

    /** Balance now of each account (id → balance), shown under the account picker. */
    val accountBalances: StateFlow<Map<Long, Long>> = c.accountBalances
        .map { list -> list.associate { it.account.id to it.balance } }
        .stateIn(viewModelScope, whileSubscribed, emptyMap())

    /** What each person owes / is owed now, shown as a hint under the person picker. */
    val loans: StateFlow<LoanSummary?> = c.loans.stateIn(viewModelScope, whileSubscribed, null)

    /** A snackbar message, turned into words on screen (UiText.asString). */
    private val _message = MutableStateFlow<UiText?>(null)
    val message: StateFlow<UiText?> = _message.asStateFlow()
    fun messageShown() { _message.value = null }

    /** Adds a person from the form; [onAdded] gets the new id to select. */
    fun addPerson(name: String, initialLent: Long, initialDebt: Long, onAdded: (Long) -> Unit) = viewModelScope.launch {
        if (name.isBlank()) return@launch
        when (val r = c.peopleRepo.save(null, name, initialLent, initialDebt)) {
            is PeopleRepository.SaveResult.Saved -> onAdded(r.id)
            is PeopleRepository.SaveResult.NameTaken -> _message.value = UiText.res(R.string.loans_name_taken, r.name)
        }
    }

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

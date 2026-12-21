package app.balancetracker.ui.loans

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.balancetracker.AppContainer
import app.balancetracker.R
import app.balancetracker.data.LoanSummary
import app.balancetracker.data.PeopleRepository
import app.balancetracker.data.PersonBalance
import app.balancetracker.data.db.Account
import app.balancetracker.data.db.Person
import app.balancetracker.data.db.Txn
import app.balancetracker.ui.UiText
import app.balancetracker.ui.whileSubscribed
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Shared by the people list and one person's screen: messages and person edits. */
abstract class PeopleEditViewModel(protected val c: AppContainer) : ViewModel() {
    /** A snackbar message, turned into words on screen (UiText.asString). */
    private val _message = MutableStateFlow<UiText?>(null)
    val message: StateFlow<UiText?> = _message.asStateFlow()
    fun messageShown() { _message.value = null }

    /** Adds ([existing] == null) or updates a person; [onDone] runs only when saved. */
    fun save(existing: Person?, name: String, initialLent: Long, initialDebt: Long, onDone: () -> Unit) = viewModelScope.launch {
        if (name.isBlank()) return@launch
        when (val r = c.peopleRepo.save(existing, name, initialLent, initialDebt)) {
            is PeopleRepository.SaveResult.Saved -> onDone()
            is PeopleRepository.SaveResult.NameTaken -> _message.value = UiText.res(R.string.loans_name_taken, r.name)
        }
    }

    fun setArchived(p: Person, archived: Boolean) = viewModelScope.launch { c.peopleRepo.setArchived(p, archived) }

    /** Only people without entries can be deleted; others should be archived. */
    fun delete(p: Person, onDone: () -> Unit) = viewModelScope.launch {
        if (c.peopleRepo.deleteIfUnused(p)) {
            onDone()
        } else {
            _message.value = UiText.res(R.string.loans_has_entries, p.name)
        }
    }
}

/** Every person with what they owe / are owed, and the totals. */
class LoansViewModel(c: AppContainer) : PeopleEditViewModel(c) {
    /** null while loading. */
    val summary: StateFlow<LoanSummary?> = c.loans.stateIn(viewModelScope, whileSubscribed, null)
}

/** One person: their balance and entries. */
class PersonViewModel(c: AppContainer, val personId: Long) : PeopleEditViewModel(c) {
    val state: StateFlow<PersonState> = c.loans
        .map { s -> PersonState(loaded = true, balance = s.of(personId)) }
        .stateIn(viewModelScope, whileSubscribed, PersonState(loaded = false, balance = null))

    /** Every account by id: entries name their account when there is more than one. */
    val accountsById: StateFlow<Map<Long, Account>> = c.accountsById.stateIn(viewModelScope, whileSubscribed, emptyMap())

    /** Their lent / debt entries, newest first. */
    val entries: StateFlow<List<Txn>> = c.db.txnDao().observeByPerson(personId).stateIn(viewModelScope, whileSubscribed, emptyList())
}

/** [balance] null once loaded = the person no longer exists (deleted). */
data class PersonState(val loaded: Boolean, val balance: PersonBalance?)

package app.balancetracker.ui.accounts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.balancetracker.AppContainer
import app.balancetracker.R
import app.balancetracker.data.AccountBalance
import app.balancetracker.data.AccountsRepository
import app.balancetracker.data.db.Account
import app.balancetracker.ui.UiText
import app.balancetracker.ui.whileSubscribed
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Every account with its balance; add, edit, archive, delete. */
class AccountsViewModel(private val c: AppContainer) : ViewModel() {
    /** null while loading. */
    val balances: StateFlow<List<AccountBalance>?> = c.accountBalances.stateIn(viewModelScope, whileSubscribed, null)

    /** The start date (epoch day): starting balances are from that day. */
    val startEpochDay: StateFlow<Long?> = c.settingsStore.settings.map { it.initialBalanceEpochDay }
        .stateIn(viewModelScope, whileSubscribed, null)

    /** A snackbar message, turned into words on screen (UiText.asString). */
    private val _message = MutableStateFlow<UiText?>(null)
    val message: StateFlow<UiText?> = _message.asStateFlow()
    fun messageShown() { _message.value = null }

    /** Adds ([existing] == null) or updates an account; [onDone] runs only when saved. */
    fun save(existing: Account?, name: String, opening: Long, onDone: () -> Unit) = viewModelScope.launch {
        if (name.isBlank() && existing?.isMain != true) return@launch
        when (val r = c.accountsRepo.save(existing, name, opening)) {
            is AccountsRepository.SaveResult.Saved -> onDone()
            is AccountsRepository.SaveResult.NameTaken -> _message.value = UiText.res(R.string.accounts_name_taken, r.name)
        }
    }

    fun setArchived(a: Account, archived: Boolean) = viewModelScope.launch { c.accountsRepo.setArchived(a, archived) }

    /** Only accounts without entries can be deleted; others should be archived. */
    fun delete(a: Account, displayName: String, onDone: () -> Unit) = viewModelScope.launch {
        if (c.accountsRepo.deleteIfUnused(a)) {
            onDone()
        } else {
            _message.value = UiText.res(R.string.accounts_in_use, displayName)
        }
    }
}

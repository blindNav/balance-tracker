package app.balancetracker.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.balancetracker.AppContainer
import app.balancetracker.data.AppSettings
import app.balancetracker.data.db.Account
import app.balancetracker.ui.AppLanguage
import app.balancetracker.ui.Languages
import app.balancetracker.ui.whileSubscribed
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    val settings: StateFlow<AppSettings?> =
        c.settingsStore.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** All accounts (archived too): the initial balance is the main account's once there are others. */
    val accounts: StateFlow<List<Account>> = c.accounts.stateIn(viewModelScope, whileSubscribed, emptyList())

    fun setInitialBalance(amount: Long, epochDay: Long) =
        viewModelScope.launch { c.settingsStore.setInitialBalance(amount, epochDay) }

    /** Keeps a copy for the reminder / exports (below Android 13), then switches the screens. */
    fun setLanguage(lang: AppLanguage) = viewModelScope.launch {
        c.settingsStore.setLanguage(lang.tag)
        Languages.apply(lang)
    }

    fun finishOnboarding(onDone: () -> Unit) = viewModelScope.launch {
        c.settingsStore.setOnboardingDone()
        onDone()
    }
}

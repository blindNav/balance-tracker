package app.balancetracker.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.balancetracker.AppContainer
import app.balancetracker.data.AppSettings
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    val settings: StateFlow<AppSettings?> =
        c.settingsStore.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setInitialBalance(amount: Long, epochDay: Long) =
        viewModelScope.launch { c.settingsStore.setInitialBalance(amount, epochDay) }

    fun finishOnboarding(onDone: () -> Unit) = viewModelScope.launch {
        c.settingsStore.setOnboardingDone()
        onDone()
    }
}

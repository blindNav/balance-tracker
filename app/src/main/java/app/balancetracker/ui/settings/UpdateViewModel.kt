package app.balancetracker.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.balancetracker.AppContainer
import app.balancetracker.ui.whileSubscribed
import app.balancetracker.update.UpdateResult
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** App version + update check against GitHub Releases. */
class UpdateViewModel(private val c: AppContainer) : ViewModel() {
    val installedVersion: String = c.appVersion
    val result: StateFlow<UpdateResult?> = c.updateResult.asStateFlow()
    val checking: StateFlow<Boolean> = c.updateChecking.asStateFlow()
    val autoCheck: StateFlow<Boolean> = c.settingsStore.settings.map { it.autoUpdateCheck }
        .stateIn(viewModelScope, whileSubscribed, true)

    fun checkNow() { c.checkForUpdates() }
    fun setAutoCheck(enabled: Boolean) = viewModelScope.launch { c.settingsStore.setAutoUpdateCheck(enabled) }
}

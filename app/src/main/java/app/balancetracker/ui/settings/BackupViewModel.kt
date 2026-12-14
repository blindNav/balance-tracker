package app.balancetracker.ui.settings

import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.balancetracker.AppContainer
import app.balancetracker.data.AppSettings
import app.balancetracker.data.backup.BackupData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Backup to / restore from a file picked with the system picker (e.g. Google Drive). */
class BackupViewModel(private val c: AppContainer) : ViewModel() {
    val settings: StateFlow<AppSettings?> = c.settingsStore.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val autoBackupError: StateFlow<String?> = c.autoBackupError

    data class PendingRestore(val data: BackupData)

    private val _pending = MutableStateFlow<PendingRestore?>(null)
    val pending: StateFlow<PendingRestore?> = _pending.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** User created / picked the backup file (e.g. in Google Drive): remember it and write it now. */
    fun chooseTarget(uri: Uri) = viewModelScope.launch {
        c.backup.rememberAccess(uri)
        c.settingsStore.setBackupUri(uri.toString())
        backup(uri)
    }

    fun backupNow() {
        settings.value?.backupUri?.let { viewModelScope.launch { backup(it.toUri()) } }
    }

    private suspend fun backup(uri: Uri) {
        _busy.value = true
        _message.value = runCatching { c.backup.backupTo(uri) }.fold(
            onSuccess = { "Backed up ${it.transactions.size} transactions." },
            onFailure = { "Backup failed (${it.message ?: it.javaClass.simpleName}). Choose the backup file again." },
        )
        _busy.value = false
    }

    fun setAutoBackup(enabled: Boolean) = viewModelScope.launch { c.settingsStore.setAutoBackup(enabled) }

    fun prepareRestore(uri: Uri) = viewModelScope.launch {
        runCatching { c.backup.read(uri) }
            .onSuccess { _pending.value = PendingRestore(it) }
            .onFailure { _message.value = "Cannot restore: ${it.message ?: it.javaClass.simpleName}" }
    }

    fun cancelRestore() { _pending.value = null }

    fun confirmRestore(onDone: () -> Unit) = viewModelScope.launch {
        val p = _pending.value ?: return@launch
        _pending.value = null
        _busy.value = true
        runCatching { c.backup.restore(p.data) }
            .onSuccess {
                _message.value = "Restored ${p.data.transactions.size} transactions."
                onDone()
            }
            .onFailure { _message.value = "Restore failed: ${it.message ?: it.javaClass.simpleName}" }
        _busy.value = false
    }
}

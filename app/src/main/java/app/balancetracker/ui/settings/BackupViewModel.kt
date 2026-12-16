package app.balancetracker.ui.settings

import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.balancetracker.AppContainer
import app.balancetracker.R
import app.balancetracker.data.AppSettings
import app.balancetracker.data.backup.BackupData
import app.balancetracker.data.backup.BackupFormatException
import app.balancetracker.ui.UiText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Backup to / restore from a file picked with the system picker (e.g. Google Drive). */
class BackupViewModel(private val c: AppContainer) : ViewModel() {
    val settings: StateFlow<AppSettings?> = c.settingsStore.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Technical detail of the last auto-backup failure (not translated); null = OK. */
    val autoBackupError: StateFlow<String?> = c.autoBackupError

    data class PendingRestore(val data: BackupData)

    private val _pending = MutableStateFlow<PendingRestore?>(null)
    val pending: StateFlow<PendingRestore?> = _pending.asStateFlow()

    private val _message = MutableStateFlow<UiText?>(null)

    /** Result of the last backup / restore; turned into words on screen. */
    val message: StateFlow<UiText?> = _message.asStateFlow()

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
            onSuccess = { UiText.plural(R.plurals.backupui_backed_up, it.transactions.size) },
            onFailure = { UiText.res(R.string.backupui_backup_failed, detail(it)) },
        )
        _busy.value = false
    }

    fun setAutoBackup(enabled: Boolean) = viewModelScope.launch { c.settingsStore.setAutoBackup(enabled) }

    fun prepareRestore(uri: Uri) = viewModelScope.launch {
        runCatching { c.backup.read(uri) }
            .onSuccess { _pending.value = PendingRestore(it) }
            .onFailure { _message.value = UiText.res(R.string.backupui_cannot_restore, why(it)) }
    }

    fun cancelRestore() { _pending.value = null }

    fun confirmRestore(onDone: () -> Unit) = viewModelScope.launch {
        val p = _pending.value ?: return@launch
        _pending.value = null
        _busy.value = true
        runCatching { c.backup.restore(p.data) }
            .onSuccess {
                _message.value = UiText.plural(R.plurals.backupui_restored, p.data.transactions.size)
                onDone()
            }
            .onFailure { _message.value = UiText.res(R.string.backupui_restore_failed, why(it)) }
        _busy.value = false
    }

    /** Why a backup file cannot be used: a translated reason for a bad file, else the technical detail. */
    private fun why(e: Throwable): UiText = when (e) {
        is BackupFormatException -> when (e.reason) {
            BackupFormatException.Reason.NOT_A_BACKUP -> UiText.res(R.string.backup_error_not_backup)
            BackupFormatException.Reason.NEWER_VERSION -> UiText.res(R.string.backup_error_newer)
            BackupFormatException.Reason.DAMAGED -> UiText.res(R.string.backup_error_damaged, e.message.orEmpty())
        }
        else -> detail(e)
    }

    /** Technical detail from the system, shown as is (not translated). */
    private fun detail(e: Throwable): UiText = UiText.Raw(e.message ?: e.javaClass.simpleName)
}

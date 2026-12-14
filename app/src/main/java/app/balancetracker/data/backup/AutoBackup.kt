package app.balancetracker.data.backup

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * While auto backup is on: rewrite the backup file [DEBOUNCE_MS] after the last change to anything
 * the file stores.
 *
 * @param target the backup file while auto backup is on, else null.
 * @param changes subscribed again for each target; emits on every change to stored data.
 * @param write writes the backup file.
 */
class AutoBackup(
    private val target: Flow<String?>,
    private val changes: () -> Flow<Unit>,
    private val write: suspend (String) -> Unit,
) {
    private val _error = MutableStateFlow<String?>(null)

    /** Last auto-backup failure, shown in Settings; null = OK or auto backup off. */
    val error: StateFlow<String?> = _error.asStateFlow()

    /** Runs until cancelled. */
    @OptIn(FlowPreview::class)
    suspend fun run() {
        target.distinctUntilChanged().collectLatest { uri ->
            if (uri == null) {
                _error.value = null // auto backup off: an old error no longer applies
                return@collectLatest
            }
            changes().debounce(DEBOUNCE_MS).collect {
                _error.value = try {
                    write(uri)
                    null
                } catch (e: CancellationException) {
                    throw e // the backup file or the switch changed meanwhile: not a failure
                } catch (e: Exception) {
                    e.message ?: e.javaClass.simpleName
                }
            }
        }
    }

    companion object {
        const val DEBOUNCE_MS = 3_000L
    }
}

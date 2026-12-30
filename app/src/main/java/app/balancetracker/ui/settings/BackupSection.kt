package app.balancetracker.ui.settings

import androidx.core.net.toUri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.R
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.asString
import app.balancetracker.ui.components.SectionCard
import app.balancetracker.ui.components.SwitchRow
import app.balancetracker.ui.formatDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val DEFAULT_FILE_NAME = "balance-tracker-backup.json"

/**
 * Backup card. In the file picker choose "Drive" (or any other place); the Google Drive app
 * then uploads the file. [backupControls] = false shows only "Restore" (used in onboarding).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackupSection(backupControls: Boolean = true, onRestored: () -> Unit = {}) {
    val vm = appViewModel { BackupViewModel(it) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val autoError by vm.autoBackupError.collectAsStateWithLifecycle()
    val s = settings ?: return

    val createFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let(vm::chooseTarget)
    }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(vm::prepareRestore)
    }

    SectionCard(stringResource(if (backupControls) R.string.backupui_title else R.string.backupui_title_onboarding)) {
        if (backupControls) {
            Text(
                stringResource(R.string.backupui_info),
                style = MaterialTheme.typography.bodySmall,
            )
            val fileName = rememberDisplayName(s.backupUri)
            Text(
                when {
                    s.backupUri == null -> stringResource(R.string.backupui_file_not_chosen)
                    fileName == null -> stringResource(R.string.backupui_file_chosen)
                    else -> stringResource(R.string.backupui_file_name, fileName)
                },
            )
            Text(
                s.lastBackupMillis?.let { stringResource(R.string.backupui_last_backup, formatDateTime(it)) }
                    ?: stringResource(R.string.backupui_last_backup_never),
            )

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (s.backupUri != null) {
                    Button(enabled = !busy, onClick = vm::backupNow) { Text(stringResource(R.string.backupui_back_up_now)) }
                }
                OutlinedButton(enabled = !busy, onClick = { createFile.launch(DEFAULT_FILE_NAME) }) {
                    Text(stringResource(if (s.backupUri == null) R.string.backupui_choose_file else R.string.backupui_change_file))
                }
            }
            if (s.backupUri != null && s.backupPaused) {
                Text(stringResource(R.string.backupui_paused))
            } else if (s.backupUri != null) {
                SwitchRow(
                    title = stringResource(R.string.backupui_auto),
                    subtitle = stringResource(R.string.backupui_auto_info),
                    checked = s.autoBackup,
                    onCheckedChange = { vm.setAutoBackup(it) },
                )
                if (s.autoBackup && autoError != null) {
                    Text(stringResource(R.string.backupui_auto_failed, autoError.orEmpty()), color = MaterialTheme.colorScheme.error)
                }
            }
        } else {
            Text(stringResource(R.string.backupui_restore_info))
        }

        OutlinedButton(enabled = !busy, onClick = { openFile.launch(arrayOf("*/*")) }) {
            Text(stringResource(R.string.backupui_restore_from_file))
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        message?.let { Text(it.asString(), style = MaterialTheme.typography.bodyMedium) }
    }

    pending?.let { p ->
        AlertDialog(
            onDismissRequest = vm::cancelRestore,
            title = { Text(stringResource(R.string.backupui_replace_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.backupui_replace_text,
                        formatDateTime(p.data.exportedAt),
                        p.data.appVersion,
                        pluralStringResource(R.plurals.backupui_count_transactions, p.data.transactions.size, p.data.transactions.size),
                        pluralStringResource(R.plurals.backupui_count_categories, p.data.categories.size, p.data.categories.size),
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.confirmRestore(onRestored) }) { Text(stringResource(R.string.backupui_replace)) }
            },
            dismissButton = { TextButton(onClick = vm::cancelRestore) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

/** File name shown by the provider (e.g. Drive), or null if it can't be read. */
@Composable
private fun rememberDisplayName(uri: String?): String? {
    val context = LocalContext.current
    val name by produceState<String?>(null, uri) {
        value = uri?.let {
            withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.query(it.toUri(), arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                }.getOrNull()
            }
        }
    }
    return name
}

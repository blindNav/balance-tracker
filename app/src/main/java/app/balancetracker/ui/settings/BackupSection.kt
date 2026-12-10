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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.ui.BackupViewModel
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.SectionCard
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

    SectionCard(if (backupControls) "Backup to Google Drive" else "Have a backup file?") {
        if (backupControls) {
            Text(
                "Saves all your data in one file. Tap \"Choose backup file\", open the menu (☰) in the " +
                    "picker, choose Drive and a folder, then Save. After that, \"Back up now\" updates the same file.",
                style = MaterialTheme.typography.bodySmall,
            )
            val fileName = rememberDisplayName(s.backupUri)
            Text(
                if (s.backupUri == null) "Backup file: not chosen" else "Backup file: ${fileName ?: "chosen"}",
            )
            Text("Last backup: " + (s.lastBackupMillis?.let(::formatDateTime) ?: "never"))

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (s.backupUri != null) Button(enabled = !busy, onClick = vm::backupNow) { Text("Back up now") }
                OutlinedButton(enabled = !busy, onClick = { createFile.launch(DEFAULT_FILE_NAME) }) {
                    Text(if (s.backupUri == null) "Choose backup file" else "Change file")
                }
            }
            if (s.backupUri != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Back up automatically")
                        Text(
                            "Updates the file a few seconds after each change, while the app is open.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Switch(checked = s.autoBackup, onCheckedChange = vm::setAutoBackup)
                }
                if (s.autoBackup && autoError != null) {
                    Text("Auto backup failed: $autoError", color = MaterialTheme.colorScheme.error)
                }
            }
        } else {
            Text("Restore your data from a backup file (for example, from Google Drive).")
        }

        OutlinedButton(enabled = !busy, onClick = { openFile.launch(arrayOf("*/*")) }) { Text("Restore from file") }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }

    pending?.let { p ->
        AlertDialog(
            onDismissRequest = vm::cancelRestore,
            title = { Text("Replace all data?") },
            text = {
                Text(
                    "Backup from ${formatDateTime(p.data.exportedAt)} (app ${p.data.appVersion}): " +
                        "${p.data.transactions.size} transactions, ${p.data.categories.size} categories.\n\n" +
                        "Everything currently in the app will be replaced. This cannot be undone.",
                )
            },
            confirmButton = { TextButton(onClick = { vm.confirmRestore(onRestored) }) { Text("Replace") } },
            dismissButton = { TextButton(onClick = vm::cancelRestore) { Text("Cancel") } },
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

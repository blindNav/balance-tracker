package app.balancetracker.ui.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.balancetracker.R
import app.balancetracker.data.db.Account
import app.balancetracker.ui.components.ConfirmDeleteDialog
import app.balancetracker.ui.formatEpochDay
import app.balancetracker.ui.formatVnd
import app.balancetracker.ui.parseAmount

/** The account's name; the main account's default name (in the app language) while it has none. */
val Account.displayName: String
    @Composable get() = name.ifBlank { stringResource(R.string.accounts_main_default) }

/** Name of account [id], or "Unknown account" when it no longer exists. */
@Composable
fun accountName(accounts: Map<Long, Account>, id: Long): String =
    accounts[id]?.displayName ?: stringResource(R.string.accounts_unknown)

/** Transfers between accounts: not income, spending or lent / debt. */
val TransferColor: Color
    @Composable get() = MaterialTheme.colorScheme.secondary

/** A titled row of account chips (entry form, repeating-entry form). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountPicker(title: String, accounts: List<Account>, selectedId: Long?, onSelect: (Long) -> Unit, footer: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            accounts.forEach { a ->
                FilterChip(
                    selected = a.id == selectedId,
                    onClick = { onSelect(a.id) },
                    label = { Text(if (a.archived) stringResource(R.string.common_archived_name, a.displayName) else a.displayName) },
                )
            }
        }
        if (footer != null) Text(footer, style = MaterialTheme.typography.bodySmall)
    }
}

/**
 * Add ([original] == null) or edit an account: name and starting balance. The main account's
 * starting balance is the settings' initial balance ([opening] is passed in for every account).
 */
@Composable
fun AccountDialog(
    original: Account?,
    opening: Long?,
    startEpochDay: Long,
    onDismiss: () -> Unit,
    onSave: (name: String, opening: Long) -> Unit,
    onArchive: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    val isMain = original?.isMain == true
    var name by rememberSaveable { mutableStateOf(original?.name ?: "") }
    var openingText by rememberSaveable { mutableStateOf(opening?.takeIf { it > 0 }?.toString() ?: "") }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val defaultName = stringResource(R.string.accounts_main_default)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (original == null) R.string.accounts_new else R.string.accounts_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = { Text(stringResource(R.string.accounts_name)) },
                    // the main account may go back to its default name
                    placeholder = if (isMain) ({ Text(defaultName) }) else null,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = openingText,
                    onValueChange = { v -> openingText = v.filter(Char::isDigit).take(15) },
                    label = { Text(stringResource(R.string.accounts_opening)) },
                    supportingText = { Text(formatVnd(parseAmount(openingText) ?: 0)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    if (isMain) stringResource(R.string.accounts_main_note) else stringResource(R.string.accounts_opening_note, formatEpochDay(startEpochDay)),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (original != null && !isMain && (onArchive != null || onDelete != null)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (onArchive != null) {
                            TextButton(onClick = onArchive) {
                                Text(stringResource(if (original.archived) R.string.common_unarchive else R.string.common_archive))
                            }
                        }
                        if (onDelete != null) {
                            TextButton(onClick = { confirmDelete = true }) {
                                Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = isMain || name.isNotBlank(),
                onClick = { onSave(name, parseAmount(openingText) ?: 0) },
            ) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )

    if (confirmDelete && original != null && onDelete != null) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.accounts_delete_title, original.displayName),
            text = stringResource(R.string.accounts_delete_text),
            onDismiss = { confirmDelete = false },
            onConfirm = onDelete,
        )
    }
}

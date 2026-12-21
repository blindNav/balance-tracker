package app.balancetracker.ui.loans

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.balancetracker.R
import app.balancetracker.data.PersonBalance
import app.balancetracker.data.db.LoanKind
import app.balancetracker.data.db.Person
import app.balancetracker.ui.components.ConfirmDeleteDialog
import app.balancetracker.ui.formatVnd
import app.balancetracker.ui.parseAmount

/** Choice in the entry form ("I lent", …), in the app language. */
val LoanKind.choiceLabel: String
    @Composable get() = stringResource(
        when (this) {
            LoanKind.LEND -> R.string.loans_choice_lend
            LoanKind.LENT_REPAID -> R.string.loans_choice_lent_repaid
            LoanKind.BORROW -> R.string.loans_choice_borrow
            LoanKind.DEBT_REPAID -> R.string.loans_choice_debt_repaid
        },
    )

/** Title of an entry in a list: "Lent to An", "An paid back", … */
@Composable
fun LoanKind.entryTitle(name: String): String = stringResource(
    when (this) {
        LoanKind.LEND -> R.string.loans_entry_lend
        LoanKind.LENT_REPAID -> R.string.loans_entry_lent_repaid
        LoanKind.BORROW -> R.string.loans_entry_borrow
        LoanKind.DEBT_REPAID -> R.string.loans_entry_debt_repaid
    },
    name,
)

/** What saving the entry does, shown under the form. */
@Composable
fun LoanKind.effect(name: String): String = stringResource(
    when (this) {
        LoanKind.LEND -> R.string.loans_effect_lend
        LoanKind.LENT_REPAID -> R.string.loans_effect_lent_repaid
        LoanKind.BORROW -> R.string.loans_effect_borrow
        LoanKind.DEBT_REPAID -> R.string.loans_effect_debt_repaid
    },
    name,
)

/** Lent / debt amounts: not income or spending, so not green / red. */
val LoanColor: Color
    @Composable get() = MaterialTheme.colorScheme.tertiary

/** "Owes you 500.000 ₫ · You owe 0 ₫", or "Settled". */
@Composable
fun PersonBalance.statusText(): String {
    val owes = if (owesYou != 0L) stringResource(R.string.loans_owes_you, formatVnd(owesYou)) else null
    val owe = if (youOwe != 0L) stringResource(R.string.loans_you_owe, formatVnd(youOwe)) else null
    val settled = stringResource(R.string.loans_settled)
    return listOfNotNull(owes, owe).joinToString(" · ").ifEmpty { settled }
}

/** Add ([original] == null) or edit a person: name and the amounts from before tracking. */
@Composable
fun PersonDialog(
    original: Person?,
    onDismiss: () -> Unit,
    onSave: (name: String, initialLent: Long, initialDebt: Long) -> Unit,
    onArchive: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    var name by rememberSaveable { mutableStateOf(original?.name ?: "") }
    var lentText by rememberSaveable { mutableStateOf(original?.initialLent?.takeIf { it > 0 }?.toString() ?: "") }
    var debtText by rememberSaveable { mutableStateOf(original?.initialDebt?.takeIf { it > 0 }?.toString() ?: "") }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (original == null) R.string.loans_person_new else R.string.loans_person_edit)) },
        text = {
            // scrolls when the keyboard leaves the dialog little room
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = { Text(stringResource(R.string.loans_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                AmountField(lentText, { lentText = it }, stringResource(R.string.loans_already_owes_you))
                AmountField(debtText, { debtText = it }, stringResource(R.string.loans_you_already_owe))
                Text(
                    stringResource(R.string.loans_initial_note),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (original != null && (onArchive != null || onDelete != null)) {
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
                enabled = name.isNotBlank(),
                onClick = { onSave(name, parseAmount(lentText) ?: 0, parseAmount(debtText) ?: 0) },
            ) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )

    if (confirmDelete && original != null && onDelete != null) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.loans_delete_title, original.name),
            text = stringResource(R.string.loans_delete_text),
            onDismiss = { confirmDelete = false },
            onConfirm = onDelete,
        )
    }
}

@Composable
private fun AmountField(value: String, onChange: (String) -> Unit, label: String) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter(Char::isDigit).take(13)) },
        label = { Text(label) },
        supportingText = { Text(parseAmount(value)?.let(::formatVnd) ?: formatVnd(0)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

package app.balancetracker.ui.loans

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.balancetracker.data.PersonBalance
import app.balancetracker.data.db.LoanKind
import app.balancetracker.data.db.Person
import app.balancetracker.ui.components.ConfirmDeleteDialog
import app.balancetracker.ui.formatVnd
import app.balancetracker.ui.parseAmount

/** Choice in the entry form. */
val LoanKind.choiceLabel: String
    get() = when (this) {
        LoanKind.LEND -> "I lent"
        LoanKind.LENT_REPAID -> "They paid me back"
        LoanKind.BORROW -> "I borrowed"
        LoanKind.DEBT_REPAID -> "I paid back"
    }

/** Title of an entry in a list: "Lent to An", "An paid back", … */
fun LoanKind.entryTitle(name: String): String = when (this) {
    LoanKind.LEND -> "Lent to $name"
    LoanKind.LENT_REPAID -> "$name paid back"
    LoanKind.BORROW -> "Borrowed from $name"
    LoanKind.DEBT_REPAID -> "Paid back $name"
}

/** What saving the entry does, shown under the form. */
fun LoanKind.effect(name: String): String = when (this) {
    LoanKind.LEND -> "Lowers your balance and adds to what $name owes you."
    LoanKind.LENT_REPAID -> "Raises your balance and lowers what $name owes you."
    LoanKind.BORROW -> "Raises your balance and adds to what you owe $name."
    LoanKind.DEBT_REPAID -> "Lowers your balance and lowers what you owe $name."
} + " Not counted as income or spending."

/** Lent / debt amounts: not income or spending, so not green / red. */
val LoanColor: Color
    @Composable get() = MaterialTheme.colorScheme.tertiary

const val UNKNOWN_PERSON = "Unknown person"

/** "Owes you 500.000 ₫ · You owe 0 ₫", or "Settled". */
fun PersonBalance.statusText(): String {
    val parts = buildList {
        if (owesYou != 0L) add("Owes you ${formatVnd(owesYou)}")
        if (youOwe != 0L) add("You owe ${formatVnd(youOwe)}")
    }
    return parts.joinToString(" · ").ifEmpty { "Settled" }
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
        title = { Text(if (original == null) "New person" else "Edit person") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                AmountField(lentText, { lentText = it }, "Already owes you (optional)")
                AmountField(debtText, { debtText = it }, "You already owe (optional)")
                Text(
                    "Amounts from before you started tracking. They do not change your balance.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (original != null && (onArchive != null || onDelete != null)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (onArchive != null) TextButton(onClick = onArchive) { Text(if (original.archived) "Unarchive" else "Archive") }
                        if (onDelete != null) {
                            TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onSave(name, parseAmount(lentText) ?: 0, parseAmount(debtText) ?: 0) },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )

    if (confirmDelete && original != null && onDelete != null) {
        ConfirmDeleteDialog(
            title = "Delete \"${original.name}\"?",
            text = "Only possible when no entry names them. This cannot be undone.",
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

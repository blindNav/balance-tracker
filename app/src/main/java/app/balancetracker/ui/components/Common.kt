package app.balancetracker.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.R
import app.balancetracker.appContainer
import app.balancetracker.data.db.TxType
import app.balancetracker.ui.formatEpochDay
import app.balancetracker.ui.formatVnd
import app.balancetracker.ui.parseAmount
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackTopBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    TopAppBar(
        title = { Text(title) },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
            }
        },
        actions = { actions() },
    )
}

/**
 * After a transaction was deleted: shows "Transaction deleted · Undo" on the screen the user
 * returned to. Put it in every screen the edit screen can go back to.
 * If the user leaves before the message is gone, the next such screen shows it again.
 */
@Composable
fun UndoDeleteEffect(snackbar: SnackbarHostState) {
    val container = LocalContext.current.appContainer
    val deleted by container.lastDeleted.collectAsStateWithLifecycle()
    val message = stringResource(R.string.comp_txn_deleted)
    val undo = stringResource(R.string.common_undo)
    LaunchedEffect(deleted) {
        val txn = deleted ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(message, actionLabel = undo, duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) container.undoDelete(txn) else container.forgetDeleted(txn)
    }
}

/**
 * A titled card. With [onClick] the whole card is a button; its press ripple keeps to the rounded
 * corners (a clickable modifier outside the card would draw a square one).
 */
@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.surfaceContainer,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val colors = CardDefaults.cardColors(containerColor = container)
    val body: @Composable ColumnScope.() -> Unit = {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
    if (onClick != null) {
        Card(onClick = onClick, modifier = modifier.fillMaxWidth(), colors = colors, content = body)
    } else {
        Card(modifier = modifier.fillMaxWidth(), colors = colors, content = body)
    }
}

/** Amount + date form for the initial balance (onboarding and settings). */
@Composable
fun InitialBalanceForm(
    initialAmount: Long?,
    initialEpochDay: Long,
    saveLabel: String,
    onSave: (amount: Long, epochDay: Long) -> Unit,
) {
    var text by remember(initialAmount) { mutableStateOf(initialAmount?.toString() ?: "") }
    var epochDay by remember(initialEpochDay) { mutableLongStateOf(initialEpochDay) }
    var showPicker by remember { mutableStateOf(false) }
    val amount = parseAmount(text)

    OutlinedTextField(
        value = text,
        onValueChange = { v -> text = v.filter(Char::isDigit).take(15) },
        label = { Text(stringResource(R.string.comp_current_balance)) },
        supportingText = { Text(amount?.let(::formatVnd) ?: stringResource(R.string.comp_current_balance_hint)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    // The date button takes the remaining width so "Save" never wraps on narrow (360 dp) phones.
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = { showPicker = true }, modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.comp_balance_from, formatEpochDay(epochDay)), maxLines = 1)
        }
        Spacer(Modifier.width(8.dp))
        Button(enabled = amount != null, onClick = { amount?.let { onSave(it, epochDay) } }) { Text(saveLabel) }
    }
    Text(
        stringResource(R.string.comp_balance_not_counted),
        style = MaterialTheme.typography.bodySmall,
    )

    if (showPicker) {
        DatePickerPopup(LocalDate.ofEpochDay(epochDay), onDismiss = { showPicker = false }) { epochDay = it.toEpochDay() }
    }
}

/**
 * The "Add" button of a screen. Its text is not exposed to accessibility / tests, so it carries
 * [description] (e.g. "Add transaction").
 */
@Composable
fun AddFab(description: String, onClick: () -> Unit, text: String = stringResource(R.string.common_add)) {
    ExtendedFloatingActionButton(
        modifier = Modifier.semantics { contentDescription = description },
        onClick = onClick,
        icon = { Icon(Icons.Filled.Add, contentDescription = null) },
        text = { Text(text) },
    )
}

/** Spending / Income switch (transaction, category and repeating-entry forms). */
@Composable
fun TxTypeSelector(type: TxType, onChange: (TxType) -> Unit, modifier: Modifier = Modifier) {
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        listOf(TxType.EXPENSE to R.string.common_spending, TxType.INCOME to R.string.common_income).forEachIndexed { i, (t, label) ->
            SegmentedButton(
                selected = type == t,
                onClick = { onChange(t) },
                shape = SegmentedButtonDefaults.itemShape(index = i, count = 2),
            ) { Text(stringResource(label)) }
        }
    }
}

/** "Delete …?" confirmation with a red Delete button. */
@Composable
fun ConfirmDeleteDialog(title: String, text: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/** A setting with a switch; the whole row (text included) toggles it, at least 48 dp tall. */
@Composable
fun SwitchRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, subtitle: String? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

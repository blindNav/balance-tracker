package app.balancetracker.ui.txn

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.BackTopBar
import app.balancetracker.ui.components.ColorDot
import app.balancetracker.ui.components.ConfirmDeleteDialog
import app.balancetracker.ui.components.DatePickerPopup
import app.balancetracker.ui.components.TimePickerPopup
import app.balancetracker.ui.components.TxTypeSelector
import app.balancetracker.ui.formatDate
import app.balancetracker.ui.formatVnd
import app.balancetracker.ui.parseAmount
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

/** Add a transaction (id == null) or edit / delete an existing one. */
@Composable
fun TxnEditScreen(id: Long?, presetDate: LocalDate? = null, onBack: () -> Unit) {
    val vm = appViewModel { TxnEditViewModel(it, id) }
    val loaded by vm.loaded.collectAsStateWithLifecycle()
    if (!loaded) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    TxnForm(vm, vm.original, presetDate, onBack)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TxnForm(vm: TxnEditViewModel, original: Txn?, presetDate: LocalDate?, onBack: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val categories by vm.categories.collectAsStateWithLifecycle()

    // Only the first value is used (initial value of the saved fields below): compute it once.
    val startDt = remember {
        original?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it.timestamp), zone) }
            ?: LocalDateTime.now().withSecond(0).withNano(0).let { now -> presetDate?.let { now.with(it) } ?: now }
    }

    var type by rememberSaveable { mutableStateOf(original?.type ?: TxType.EXPENSE) }
    var amountText by rememberSaveable { mutableStateOf(original?.amount?.toString() ?: "") }
    var categoryId by rememberSaveable { mutableStateOf(original?.categoryId) }
    var note by rememberSaveable { mutableStateOf(original?.note ?: "") }
    var excluded by rememberSaveable { mutableStateOf(original?.excluded ?: false) }
    var date by rememberSaveable { mutableStateOf(startDt.toLocalDate()) }
    var time by rememberSaveable { mutableStateOf(startDt.toLocalTime()) }
    var showDate by rememberSaveable { mutableStateOf(false) }
    var showTime by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    val amount = parseAmount(amountText)?.takeIf { it > 0 }
    val typeCategories = categories.filter { it.type == type }
    val categoryValid = typeCategories.any { it.id == categoryId }
    val canSave = amount != null && categoryValid

    fun save() {
        val a = amount ?: return
        val txn = Txn(
            id = original?.id ?: 0,
            amount = a,
            type = type,
            timestamp = LocalDateTime.of(date, time).atZone(zone).toInstant().toEpochMilli(),
            categoryId = categoryId,
            note = note.trim().ifEmpty { null },
            excluded = excluded,
        )
        vm.save(txn, onBack)
    }

    Scaffold(
        topBar = {
            BackTopBar(if (original == null) "Add transaction" else "Edit transaction", onBack) {
                if (original != null) {
                    IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, contentDescription = "Delete") }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            TxTypeSelector(type, onChange = { type = it })

            OutlinedTextField(
                value = amountText,
                onValueChange = { v -> amountText = v.filter(Char::isDigit).take(15) },
                label = { Text("Amount (VND)") },
                supportingText = { Text(amount?.let(::formatVnd) ?: "Enter the amount") },
                // VND amounts nearly always end in thousands: one tap adds "000"
                trailingIcon = {
                    TextButton(
                        enabled = amountText.isNotEmpty() && amountText.length <= 12,
                        onClick = { amountText += "000" },
                    ) { Text("000") }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Text("Category", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                typeCategories.forEach { c ->
                    FilterChip(
                        selected = c.id == categoryId,
                        onClick = { categoryId = c.id },
                        label = { Text(if (c.archived) "${c.name} (archived)" else c.name) },
                        leadingIcon = { ColorDot(c.color, size = 10.dp) },
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { showDate = true }) { Text(formatDate(date)) }
                OutlinedButton(onClick = { showTime = true }) { Text(timeFmt.format(time)) }
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it.take(200) },
                label = { Text("Note (optional)") },
                modifier = Modifier.fillMaxWidth(),
            )

            // The whole row (text included) toggles the box.
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(value = excluded, role = Role.Checkbox, onValueChange = { excluded = it }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = excluded, onCheckedChange = null)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Transfer between my own accounts")
                    Text("Not counted in balance or totals", style = MaterialTheme.typography.bodySmall)
                }
            }

            Button(onClick = ::save, enabled = canSave, modifier = Modifier.fillMaxWidth()) { Text("Save") }
            if (amount != null && !categoryValid) {
                Text("Pick a category", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    if (showDate) DatePickerPopup(date, onDismiss = { showDate = false }) { date = it }

    if (showTime) TimePickerPopup(time.hour, time.minute, onDismiss = { showTime = false }) { h, m -> time = LocalTime.of(h, m) }

    if (confirmDelete) {
        ConfirmDeleteDialog(
            title = "Delete this transaction?",
            text = "You can undo this right after deleting.",
            onDismiss = { confirmDelete = false },
            onConfirm = { vm.delete(onBack) },
        )
    }
}

package app.balancetracker.ui.txn

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import app.balancetracker.ui.TxnEditViewModel
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.BackTopBar
import app.balancetracker.ui.formatVnd
import app.balancetracker.ui.parseAmount
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val dateFmt = DateTimeFormatter.ofPattern("dd/MM/yyyy")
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TxnForm(vm: TxnEditViewModel, original: Txn?, presetDate: LocalDate?, onBack: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val categories by vm.categories.collectAsStateWithLifecycle()

    val startDt = original?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it.timestamp), zone) }
        ?: LocalDateTime.now().withSecond(0).withNano(0).let { now -> presetDate?.let { now.with(it) } ?: now }

    var type by rememberSaveable { mutableStateOf(original?.type ?: TxType.EXPENSE) }
    var amountText by rememberSaveable { mutableStateOf(original?.amount?.toString() ?: "") }
    var categoryId by rememberSaveable { mutableStateOf(original?.categoryId) }
    var note by rememberSaveable { mutableStateOf(original?.note ?: "") }
    var excluded by rememberSaveable { mutableStateOf(original?.excluded ?: false) }
    var date by rememberSaveable { mutableStateOf(startDt.toLocalDate()) }
    var time by rememberSaveable { mutableStateOf(startDt.toLocalTime()) }
    var showDate by remember { mutableStateOf(false) }
    var showTime by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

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
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(TxType.EXPENSE to "Spending", TxType.INCOME to "Income").forEachIndexed { i, (t, label) ->
                    SegmentedButton(
                        selected = type == t,
                        onClick = { type = t },
                        shape = SegmentedButtonDefaults.itemShape(index = i, count = 2),
                    ) { Text(label) }
                }
            }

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
                        leadingIcon = { Box(Modifier.size(10.dp).background(Color(c.color), CircleShape)) },
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { showDate = true }) { Text(dateFmt.format(date)) }
                OutlinedButton(onClick = { showTime = true }) { Text(timeFmt.format(time)) }
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it.take(200) },
                label = { Text("Note (optional)") },
                modifier = Modifier.fillMaxWidth(),
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = excluded, onCheckedChange = { excluded = it })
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

    if (showDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    showDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showDate = false }) { Text("Cancel") } },
        ) { DatePicker(state = state) }
    }

    if (showTime) {
        val state = rememberTimePickerState(initialHour = time.hour, initialMinute = time.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { showTime = false },
            confirmButton = {
                TextButton(onClick = {
                    time = LocalTime.of(state.hour, state.minute)
                    showTime = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showTime = false }) { Text("Cancel") } },
            text = { TimePicker(state = state) },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this transaction?") },
            text = { Text("You can undo this right after deleting.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    vm.delete(onBack)
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

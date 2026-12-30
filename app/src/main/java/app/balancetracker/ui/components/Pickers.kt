package app.balancetracker.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.balancetracker.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Material date picker for a [LocalDate]. The picker works in UTC millis, so the date is converted
 * at UTC both ways (never in the device zone, which could shift it by a day).
 * Only dates in [years] can be picked.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickerPopup(
    initial: LocalDate,
    onDismiss: () -> Unit,
    years: IntRange = DatePickerDefaults.YearRange,
    onPick: (LocalDate) -> Unit,
) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        yearRange = years,
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                onDismiss()
            }) { Text(stringResource(R.string.comp_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    ) { DatePicker(state = state) }
}

/** Material 24-hour time picker. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimePickerPopup(hour: Int, minute: Int, onDismiss: () -> Unit, onPick: (hour: Int, minute: Int) -> Unit) {
    val state = rememberTimePickerState(initialHour = hour, initialMinute = minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                onPick(state.hour, state.minute)
                onDismiss()
            }) { Text(stringResource(R.string.comp_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
        text = { TimePicker(state = state) },
    )
}

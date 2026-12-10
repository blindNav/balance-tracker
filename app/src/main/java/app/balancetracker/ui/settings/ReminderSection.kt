package app.balancetracker.ui.settings

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.balancetracker.AppContainer
import app.balancetracker.data.AppSettings
import app.balancetracker.reminder.Reminder
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.SectionCard
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ReminderViewModel(private val c: AppContainer) : ViewModel() {
    val settings: StateFlow<AppSettings?> = c.settingsStore.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun set(enabled: Boolean, minutes: Int, onlyIfEmpty: Boolean) =
        viewModelScope.launch { c.settingsStore.setReminder(enabled, minutes, onlyIfEmpty) }
}

/** Settings card for the optional daily "enter your spending" notification. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderSection() {
    val vm = appViewModel { ReminderViewModel(it) }
    val s = vm.settings.collectAsStateWithLifecycle().value ?: return
    val context = LocalContext.current
    var pickTime by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        if (granted) vm.set(true, s.reminderMinutes, s.reminderOnlyIfEmpty)
    }
    val time = "%02d:%02d".format(s.reminderMinutes / 60, s.reminderMinutes % 60)

    SectionCard("Daily reminder") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Remind me to enter spending")
                Text("One notification a day at the time below.", style = MaterialTheme.typography.bodySmall)
            }
            Switch(
                checked = s.reminderEnabled,
                onCheckedChange = { on ->
                    // canNotify() is always true below Android 13, so this only asks on 13+
                    if (on && !Reminder.canNotify(context)) {
                        askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        vm.set(on, s.reminderMinutes, s.reminderOnlyIfEmpty)
                    }
                },
            )
        }
        if (denied) {
            Text(
                "Notifications are blocked for this app. Allow them in the phone's Settings → Apps → Balance Tracker → Notifications.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (s.reminderEnabled) {
            OutlinedButton(onClick = { pickTime = true }) { Text("Time: $time") }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Only on days with nothing entered", Modifier.weight(1f))
                Switch(checked = s.reminderOnlyIfEmpty, onCheckedChange = { vm.set(true, s.reminderMinutes, it) })
            }
        }
    }

    if (pickTime) {
        val state = rememberTimePickerState(initialHour = s.reminderMinutes / 60, initialMinute = s.reminderMinutes % 60, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            confirmButton = {
                TextButton(onClick = {
                    vm.set(true, state.hour * 60 + state.minute, s.reminderOnlyIfEmpty)
                    pickTime = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Cancel") } },
            text = { TimePicker(state = state) },
        )
    }
}

package app.balancetracker.ui.settings

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.balancetracker.AppContainer
import app.balancetracker.R
import app.balancetracker.data.AppSettings
import app.balancetracker.reminder.Reminder
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.SectionCard
import app.balancetracker.ui.components.SwitchRow
import app.balancetracker.ui.components.TimePickerPopup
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

    SectionCard(stringResource(R.string.settings_reminder_title)) {
        SwitchRow(
            title = stringResource(R.string.settings_reminder_switch),
            subtitle = stringResource(R.string.settings_reminder_switch_info),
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
        if (denied) {
            Text(
                stringResource(R.string.settings_reminder_blocked),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (s.reminderEnabled) {
            OutlinedButton(onClick = { pickTime = true }) { Text(stringResource(R.string.settings_reminder_time, time)) }
            SwitchRow(
                title = stringResource(R.string.settings_reminder_only_if_empty),
                checked = s.reminderOnlyIfEmpty,
                onCheckedChange = { vm.set(true, s.reminderMinutes, it) },
            )
        }
    }

    if (pickTime) {
        TimePickerPopup(s.reminderMinutes / 60, s.reminderMinutes % 60, onDismiss = { pickTime = false }) { h, m ->
            vm.set(true, h * 60 + m, s.reminderOnlyIfEmpty)
        }
    }
}

package app.balancetracker.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.ui.SettingsViewModel
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.BackTopBar
import app.balancetracker.ui.components.InitialBalanceForm
import app.balancetracker.ui.components.SectionCard
import app.balancetracker.ui.formatEpochDay
import app.balancetracker.ui.formatVnd

@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenCategories: () -> Unit) {
    val vm = appViewModel { SettingsViewModel(it) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val s = settings ?: return
    var editBalance by remember { mutableStateOf(false) }

    Scaffold(topBar = { BackTopBar("Settings", onBack) }) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionCard("Initial balance") {
                Text(
                    (s.initialBalance?.let(::formatVnd) ?: "Not set") +
                        " · counting from ${formatEpochDay(s.initialBalanceEpochDay)}",
                )
                if (editBalance) {
                    InitialBalanceForm(s.initialBalance, s.initialBalanceEpochDay, "Save") { a, d ->
                        vm.setInitialBalance(a, d)
                        editBalance = false
                    }
                } else {
                    OutlinedButton(onClick = { editBalance = true }) { Text("Edit") }
                }
            }

            BackupSection()

            UpdateSection()

            SectionCard("Data") {
                Text(
                    "Categories →",
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenCategories)
                        .padding(vertical = 8.dp),
                )
            }

            SectionCard("Privacy") {
                Text(
                    "• Data is stored only in this app's private storage on the phone " +
                        "(database balance.db + settings). Other apps cannot read it.\n" +
                        "• Uninstalling the app deletes it — keep a backup file.\n" +
                        "• Only permission: internet, used for one thing — asking GitHub if a newer " +
                        "version exists. No data of yours is sent. No notification or SMS access.\n" +
                        "• Backups go only to the file you choose.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

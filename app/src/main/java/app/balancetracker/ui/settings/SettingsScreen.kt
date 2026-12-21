package app.balancetracker.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.wrapContentHeight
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.R
import app.balancetracker.ui.accounts.displayName
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.BackTopBar
import app.balancetracker.ui.components.InitialBalanceForm
import app.balancetracker.ui.components.SectionCard
import app.balancetracker.ui.formatEpochDay
import app.balancetracker.ui.formatVnd

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenCategories: () -> Unit,
    onOpenRecurring: () -> Unit,
    onOpenLoans: () -> Unit,
    onOpenAccounts: () -> Unit,
    onOpenBankLoans: () -> Unit,
) {
    val vm = appViewModel { SettingsViewModel(it) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val s = settings ?: return
    var editBalance by remember { mutableStateOf(false) }

    Scaffold(topBar = { BackTopBar(stringResource(R.string.common_settings), onBack) }) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                // the keyboard (initial balance) must not cover the field being typed in
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LanguageSection()

            SectionCard(stringResource(R.string.settings_initial_balance)) {
                Text(
                    stringResource(
                        R.string.settings_balance_line,
                        s.initialBalance?.let(::formatVnd) ?: stringResource(R.string.settings_balance_not_set),
                        formatEpochDay(s.initialBalanceEpochDay),
                    ),
                )
                // With other accounts, this amount is the main account's only.
                val main = accounts.firstOrNull { it.isMain }
                if (main != null && accounts.size > 1) {
                    Text(stringResource(R.string.settings_main_account_note, main.displayName), style = MaterialTheme.typography.bodySmall)
                }
                if (editBalance) {
                    InitialBalanceForm(s.initialBalance, s.initialBalanceEpochDay, stringResource(R.string.common_save)) { a, d ->
                        vm.setInitialBalance(a, d)
                        editBalance = false
                    }
                } else {
                    OutlinedButton(onClick = { editBalance = true }) { Text(stringResource(R.string.common_edit)) }
                }
            }

            BackupSection()

            ExportSection()

            ReminderSection()

            UpdateSection()

            SectionCard(stringResource(R.string.settings_data)) {
                listOf(
                    R.string.settings_open_accounts to onOpenAccounts,
                    R.string.settings_open_categories to onOpenCategories,
                    R.string.settings_open_recurring to onOpenRecurring,
                    R.string.settings_open_loans to onOpenLoans,
                    R.string.settings_open_bank_loans to onOpenBankLoans,
                ).forEach { (label, action) ->
                    Text(
                        stringResource(label),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable(role = Role.Button, onClick = action)
                            .wrapContentHeight(Alignment.CenterVertically),
                    )
                }
            }

            SectionCard(stringResource(R.string.settings_privacy)) {
                Text(
                    stringResource(R.string.settings_privacy_text),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

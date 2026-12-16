package app.balancetracker.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.R
import app.balancetracker.ui.settings.SettingsViewModel
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.InitialBalanceForm
import app.balancetracker.ui.components.SectionCard
import app.balancetracker.ui.formatEpochDay
import app.balancetracker.ui.formatVnd
import app.balancetracker.ui.settings.BackupSection

@Composable
fun OnboardingScreen(onFinished: () -> Unit) {
    val vm = appViewModel { SettingsViewModel(it) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val s = settings ?: return

    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.onboarding_title), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(R.string.onboarding_intro),
            style = MaterialTheme.typography.bodyMedium,
        )

        SectionCard(stringResource(R.string.settings_initial_balance)) {
            if (s.initialBalance != null) {
                Text(stringResource(R.string.onboarding_balance_saved, formatVnd(s.initialBalance), formatEpochDay(s.initialBalanceEpochDay)))
            }
            InitialBalanceForm(
                initialAmount = s.initialBalance,
                initialEpochDay = s.initialBalanceEpochDay,
                saveLabel = stringResource(R.string.common_save),
                onSave = vm::setInitialBalance,
            )
        }

        BackupSection(backupControls = false, onRestored = onFinished)

        Button(
            enabled = s.initialBalance != null,
            onClick = { vm.finishOnboarding(onFinished) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.onboarding_finish)) }
    }
}

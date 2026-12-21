package app.balancetracker.ui

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.balancetracker.R
import app.balancetracker.appContainer
import app.balancetracker.ui.components.AddFab
import app.balancetracker.ui.components.UndoDeleteEffect
import app.balancetracker.ui.history.HistoryTab
import app.balancetracker.ui.home.HomeTab
import app.balancetracker.ui.stats.StatsViewModel
import app.balancetracker.ui.stats.MonthTab
import app.balancetracker.ui.stats.YearTab
import java.time.LocalDate

private enum class Tab(@StringRes val label: Int, @StringRes val title: Int, val icon: ImageVector) {
    HOME(R.string.main_tab_home, R.string.app_name, Icons.Filled.Home),
    MONTH(R.string.main_tab_month, R.string.main_tab_month, Icons.Filled.DateRange),
    YEAR(R.string.main_tab_year, R.string.main_title_year, Icons.AutoMirrored.Filled.List),
    HISTORY(R.string.main_tab_history, R.string.main_tab_history, Icons.Filled.Search),
}

/** Home / Month / Year tabs with one shared top bar, bottom bar and Add button. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    onOpenSettings: () -> Unit,
    onAdd: () -> Unit,
    onOpenTxn: (Long) -> Unit,
    onOpenDay: (LocalDate) -> Unit,
    onOpenLoans: () -> Unit,
    onOpenAccounts: () -> Unit,
    onTransfer: () -> Unit,
    onOpenBankLoans: () -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    val tabStates = rememberSaveableStateHolder()
    // Shared with MonthTab / YearTab (same ViewModel store), so Year → Month keeps the month.
    val stats = appViewModel { StatsViewModel(it) }
    val container = LocalContext.current.appContainer
    // Repeating transactions are added by AppContainer (start, new day, foreground).
    LaunchedEffect(Unit) { container.autoCheckForUpdates() }

    val snackbar = remember { SnackbarHostState() }
    UndoDeleteEffect(snackbar)

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(tab.title)) },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.common_settings))
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Icon(t.icon, contentDescription = null) },
                        label = { Text(stringResource(t.label)) },
                    )
                }
            }
        },
        floatingActionButton = {
            if (tab != Tab.YEAR) AddFab(stringResource(R.string.common_add_transaction), onAdd)
        },
    ) { padding ->
        // Each tab keeps its scroll position and filters while another tab is shown.
        tabStates.SaveableStateProvider(tab.name) {
            when (tab) {
                Tab.HOME -> HomeTab(padding, onOpenTxn, onOpenDay, onOpenLoans, onOpenAccounts, onTransfer, onOpenBankLoans)
                Tab.MONTH -> MonthTab(padding, onOpenDay)
                Tab.HISTORY -> HistoryTab(padding, onOpenTxn)
                Tab.YEAR -> YearTab(padding, onOpenMonth = { m ->
                    stats.setMonth(m)
                    tabStates.removeState(Tab.MONTH.name) // another month: start at the top
                    tab = Tab.MONTH
                })
            }
        }
    }
}

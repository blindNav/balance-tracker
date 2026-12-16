package app.balancetracker.ui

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
import app.balancetracker.appContainer
import app.balancetracker.ui.components.AddFab
import app.balancetracker.ui.components.UndoDeleteEffect
import app.balancetracker.ui.history.HistoryTab
import app.balancetracker.ui.home.HomeTab
import app.balancetracker.ui.stats.StatsViewModel
import app.balancetracker.ui.stats.MonthTab
import app.balancetracker.ui.stats.YearTab
import java.time.LocalDate

private enum class Tab(val label: String, val title: String, val icon: ImageVector) {
    HOME("Home", "Balance Tracker", Icons.Filled.Home),
    MONTH("Month", "Month", Icons.Filled.DateRange),
    YEAR("Year", "Year summary", Icons.AutoMirrored.Filled.List),
    HISTORY("History", "History", Icons.Filled.Search),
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
                title = { Text(tab.title) },
                actions = {
                    IconButton(onClick = onOpenSettings) { Icon(Icons.Filled.Settings, contentDescription = "Settings") }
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
                        label = { Text(t.label) },
                    )
                }
            }
        },
        floatingActionButton = {
            if (tab != Tab.YEAR) AddFab("Add transaction", onAdd)
        },
    ) { padding ->
        // Each tab keeps its scroll position and filters while another tab is shown.
        tabStates.SaveableStateProvider(tab.name) {
            when (tab) {
                Tab.HOME -> HomeTab(padding, onOpenTxn, onOpenDay, onOpenLoans)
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

package app.balancetracker.ui.loans

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.data.PersonBalance
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.AddFab
import app.balancetracker.ui.components.BackTopBar
import app.balancetracker.ui.components.MoneyLine
import app.balancetracker.ui.components.SectionCard
import app.balancetracker.ui.components.TxnRow
import app.balancetracker.ui.components.UndoDeleteEffect

/** One person: what they owe you / you owe them, how it adds up, and every entry. */
@Composable
fun PersonScreen(personId: Long, onBack: () -> Unit, onOpenTxn: (Long) -> Unit, onAdd: (Long) -> Unit) {
    val vm = appViewModel { PersonViewModel(it, personId) }
    val state by vm.state.collectAsStateWithLifecycle()
    val entries by vm.entries.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var editing by rememberSaveable { mutableStateOf(false) }
    UndoDeleteEffect(snackbar)

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.messageShown()
        }
    }

    val b = state.balance
    val person = b?.person
    // Deleted (here or after a restore): nothing left to show.
    LaunchedEffect(state.loaded, person) { if (state.loaded && person == null) onBack() }

    Scaffold(
        topBar = {
            BackTopBar(person?.let { if (it.archived) "${it.name} (archived)" else it.name } ?: "", onBack) {
                if (person != null) IconButton(onClick = { editing = true }) { Icon(Icons.Filled.Edit, contentDescription = "Edit person") }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = { if (person != null) AddFab("Add entry", onClick = { onAdd(personId) }) },
    ) { padding ->
        if (b == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 88.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "lent") { BreakdownCard(b) }
            item(key = "entries-title") { Text("Entries (${entries.size})", style = MaterialTheme.typography.titleMedium) }
            if (entries.isEmpty()) item(key = "empty") { Text("No entries yet. Tap Add to enter one.") }
            items(entries, key = { it.id }) { t ->
                TxnRow(t, category = null, onClick = { onOpenTxn(t.id) }, person = person)
                HorizontalDivider()
            }
        }
    }

    if (editing && person != null) {
        PersonDialog(
            original = person,
            onDismiss = { editing = false },
            onSave = { name, lent, debt -> vm.save(person, name, lent, debt) { editing = false } },
            onArchive = {
                vm.setArchived(person, !person.archived)
                editing = false
            },
            onDelete = { vm.delete(person) { editing = false } },
        )
    }
}

@Composable
private fun BreakdownCard(b: PersonBalance) {
    SectionCard("Owes you") {
        MoneyLine("Before tracking", b.initialLent, MaterialTheme.colorScheme.onSurface)
        MoneyLine("You lent", b.lent, LoanColor)
        MoneyLine("They paid back", -b.lentRepaid, LoanColor)
        HorizontalDivider()
        MoneyLine("Owes you now", b.owesYou, MaterialTheme.colorScheme.primary)
    }
    SectionCard("You owe", Modifier.padding(top = 8.dp)) {
        MoneyLine("Before tracking", b.initialDebt, MaterialTheme.colorScheme.onSurface)
        MoneyLine("You borrowed", b.borrowed, LoanColor)
        MoneyLine("You paid back", -b.debtRepaid, LoanColor)
        HorizontalDivider()
        MoneyLine("You owe now", b.youOwe, MaterialTheme.colorScheme.primary)
    }
}

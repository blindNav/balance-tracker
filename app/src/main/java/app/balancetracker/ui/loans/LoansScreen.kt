package app.balancetracker.ui.loans

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.data.LoanSummary
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.AddFab
import app.balancetracker.ui.components.BackTopBar
import app.balancetracker.ui.components.MoneyLine
import app.balancetracker.ui.components.SectionCard

/** Everyone you lent to or borrowed from: totals, and what each person owes / is owed. */
@Composable
fun LoansScreen(onBack: () -> Unit, onOpenPerson: (Long) -> Unit) {
    val vm = appViewModel { LoansViewModel(it) }
    val summary by vm.summary.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var adding by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.messageShown()
        }
    }

    Scaffold(
        topBar = { BackTopBar("Lent & debt", onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = { AddFab("Add person", onClick = { adding = true }, text = "Add person") },
    ) { padding ->
        val s = summary
        if (s == null) {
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
            item(key = "totals") { LoanTotalsCard(s) }
            item(key = "people-title") { Text("People", style = MaterialTheme.typography.titleMedium) }
            if (s.people.isEmpty()) {
                item(key = "empty") { Text("No one yet. Tap Add person, or pick \"Lent / debt\" when adding a transaction.") }
            }
            items(s.people, key = { it.person?.id ?: -1L }) { b ->
                val p = b.person
                ListItem(
                    modifier = if (p != null) Modifier.clickable { onOpenPerson(p.id) } else Modifier,
                    supportingContent = { Text(b.statusText()) },
                ) {
                    Text(
                        when {
                            p == null -> UNKNOWN_PERSON
                            p.archived -> "${p.name} (archived)"
                            else -> p.name
                        },
                        color = if (p == null || p.archived) MaterialTheme.colorScheme.outline else Color.Unspecified,
                    )
                }
                HorizontalDivider()
            }
        }
    }

    if (adding) {
        PersonDialog(
            original = null,
            onDismiss = { adding = false },
            onSave = { name, lent, debt -> vm.save(null, name, lent, debt) { adding = false } },
        )
    }
}

/** Total lent and total debt (Home and the Lent & debt screen). */
@Composable
fun LoanTotalsCard(
    s: LoanSummary,
    modifier: Modifier = Modifier,
    /** How these amounts relate to the balance. */
    showNote: Boolean = true,
    footer: (@Composable () -> Unit)? = null,
) {
    SectionCard("Lent & debt", modifier) {
        MoneyLine("Lent — others owe you", s.totalLent, LoanColor)
        MoneyLine("Debt — you owe", s.totalDebt, LoanColor)
        if (showNote) {
            Text(
                "Not part of income or spending. Lending and paying back change your balance; amounts from before tracking do not.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        footer?.invoke()
    }
}

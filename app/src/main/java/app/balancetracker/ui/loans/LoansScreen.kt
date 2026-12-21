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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.R
import app.balancetracker.data.LoanSummary
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.asString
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
    val messageText = message?.asString()
    val snackbar = remember { SnackbarHostState() }
    var adding by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(message) {
        messageText?.let {
            snackbar.showSnackbar(it)
            vm.messageShown()
        }
    }

    Scaffold(
        topBar = { BackTopBar(stringResource(R.string.loans_title), onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            val addPerson = stringResource(R.string.loans_add_person)
            AddFab(addPerson, onClick = { adding = true }, text = addPerson)
        },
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
            item(key = "people-title") { Text(stringResource(R.string.loans_people), style = MaterialTheme.typography.titleMedium) }
            if (s.people.isEmpty()) {
                item(key = "empty") { Text(stringResource(R.string.loans_empty)) }
            }
            items(s.people, key = { it.person?.id ?: -1L }) { b ->
                val p = b.person
                ListItem(
                    modifier = if (p != null) Modifier.clickable { onOpenPerson(p.id) } else Modifier,
                    supportingContent = { Text(b.statusText()) },
                ) {
                    Text(
                        when {
                            p == null -> stringResource(R.string.common_unknown_person)
                            p.archived -> stringResource(R.string.common_archived_name, p.name)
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
    onClick: (() -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
) {
    SectionCard(stringResource(R.string.loans_title), modifier, onClick = onClick) {
        MoneyLine(stringResource(R.string.loans_total_lent), s.totalLent, LoanColor)
        MoneyLine(stringResource(R.string.loans_total_debt), s.totalDebt, LoanColor)
        if (showNote) {
            Text(
                stringResource(R.string.loans_totals_note),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        footer?.invoke()
    }
}

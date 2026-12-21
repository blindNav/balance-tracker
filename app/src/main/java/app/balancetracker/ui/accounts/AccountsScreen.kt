package app.balancetracker.ui.accounts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.R
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.asString
import app.balancetracker.ui.components.AddFab
import app.balancetracker.ui.components.BackTopBar
import app.balancetracker.ui.components.SectionCard
import app.balancetracker.ui.formatVnd
import java.time.LocalDate

/** Every account with its balance and the total; add / edit accounts; start a transfer. */
@Composable
fun AccountsScreen(onBack: () -> Unit, onTransfer: () -> Unit) {
    val vm = appViewModel { AccountsViewModel(it) }
    val balances by vm.balances.collectAsStateWithLifecycle()
    val startEpochDay by vm.startEpochDay.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val messageText = message?.asString()
    val snackbar = remember { SnackbarHostState() }
    // Saved as an id so the dialog survives rotation: null = closed, NEW_ID = new account.
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }

    LaunchedEffect(message) {
        messageText?.let {
            snackbar.showSnackbar(it)
            vm.messageShown()
        }
    }

    val list = balances
    val canTransfer = (list?.count { !it.account.archived } ?: 0) >= 2

    Scaffold(
        topBar = {
            BackTopBar(stringResource(R.string.accounts_title), onBack) {
                if (canTransfer) TextButton(onClick = onTransfer) { Text(stringResource(R.string.accounts_transfer)) }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            val add = stringResource(R.string.accounts_add)
            AddFab(add, onClick = { editingId = NEW_ID }, text = add)
        },
    ) { padding ->
        if (list == null) {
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
            item(key = "intro") { Text(stringResource(R.string.accounts_intro), style = MaterialTheme.typography.bodySmall) }
            item(key = "total") {
                SectionCard(stringResource(R.string.accounts_total)) {
                    Text(
                        formatVnd(list.sumOf { it.balance }),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            items(list, key = { it.account.id }) { b ->
                val a = b.account
                ListItem(
                    modifier = Modifier.clickable { editingId = a.id },
                    supportingContent = {
                        Text(
                            if (a.archived) {
                                stringResource(R.string.accounts_archived_hint)
                            } else {
                                stringResource(R.string.accounts_opening) + ": " + formatVnd(b.opening)
                            },
                            color = if (a.archived) MaterialTheme.colorScheme.outline else Color.Unspecified,
                        )
                    },
                    trailingContent = { Text(formatVnd(b.balance), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) },
                ) {
                    Text(a.displayName, color = if (a.archived) MaterialTheme.colorScheme.outline else Color.Unspecified)
                }
                HorizontalDivider()
            }
            if (!canTransfer) {
                item(key = "need-two") { Text(stringResource(R.string.accounts_need_two), style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }

    val editing = when (val id = editingId) {
        null -> null
        NEW_ID -> null to null
        else -> list?.firstOrNull { it.account.id == id }?.let { it.account to it.opening }
    }
    if (editing != null) {
        val (account, opening) = editing
        key(editingId) {
            val name = account?.displayName ?: ""
            AccountDialog(
                original = account,
                opening = opening,
                startEpochDay = startEpochDay ?: LocalDate.now().toEpochDay(),
                onDismiss = { editingId = null },
                onSave = { n, o -> vm.save(account, n, o) { editingId = null } },
                onArchive = account?.let { a ->
                    {
                        vm.setArchived(a, !a.archived)
                        editingId = null
                    }
                },
                onDelete = account?.let { a -> { vm.delete(a, name) { editingId = null } } },
            )
        }
    }
}

private const val NEW_ID = 0L

package app.balancetracker.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.R
import app.balancetracker.data.db.TxType
import app.balancetracker.ui.accounts.displayName
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.formatVnd
import app.balancetracker.ui.components.TxnRow
import app.balancetracker.ui.components.tabContentPadding
import app.balancetracker.ui.theme.ExpenseColor
import app.balancetracker.ui.theme.IncomeColor

/** Search all transactions by note, category or amount; filter by type, category and period. */
@Composable
fun HistoryTab(padding: PaddingValues, onOpenTxn: (Long) -> Unit) {
    val vm = appViewModel { HistoryViewModel(it) }
    val f by vm.filter.collectAsStateWithLifecycle()
    val result by vm.result.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val catMap by vm.categoriesById.collectAsStateWithLifecycle()
    val people by vm.peopleById.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val accountMap by vm.accountsById.collectAsStateWithLifecycle()
    val bankLoans by vm.bankLoansById.collectAsStateWithLifecycle()

    LazyColumn(
        // results stay above the keyboard while typing a search
        Modifier.fillMaxSize().consumeWindowInsets(padding).imePadding(),
        contentPadding = tabContentPadding(padding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            OutlinedTextField(
                value = f.text,
                onValueChange = { text -> vm.update { it.copy(text = text.take(60)) } },
                // one line: a wrapped hint would make the field twice as tall
                placeholder = { Text(stringResource(R.string.history_search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (f.text.isNotEmpty()) {
                        IconButton(onClick = { vm.update { it.copy(text = "") } }) {
                            Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.history_clear))
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(Period.entries) { p ->
                    FilterChip(selected = f.period == p, onClick = { vm.update { it.copy(period = p) } }, label = { Text(stringResource(p.label)) })
                }
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val types = listOf(
                    null to R.string.history_type_all,
                    TxType.EXPENSE to R.string.common_spending,
                    TxType.INCOME to R.string.common_income,
                )
                items(types) { (t, label) ->
                    FilterChip(
                        selected = f.type == t && !f.loans,
                        onClick = {
                            vm.update { cur ->
                                // a category of the other type would match nothing: clear it
                                val keepCat = cur.categoryId?.let(catMap::get)?.takeIf { t == null || it.type == t }?.id
                                cur.copy(type = t, loans = false, categoryId = keepCat)
                            }
                        },
                        label = { Text(stringResource(label)) },
                    )
                }
                item {
                    // lent / debt entries have no category
                    FilterChip(
                        selected = f.loans,
                        onClick = { vm.update { it.copy(type = null, loans = true, categoryId = null) } },
                        label = { Text(stringResource(R.string.common_lent_debt)) },
                    )
                }
            }
        }
        if (!f.loans) item {
            val shown = categories.filter { f.type == null || it.type == f.type }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item { FilterChip(selected = f.categoryId == null, onClick = { vm.update { it.copy(categoryId = null) } }, label = { Text(stringResource(R.string.history_any_category)) }) }
                items(shown, key = { it.id }) { c ->
                    FilterChip(
                        selected = f.categoryId == c.id,
                        onClick = { vm.update { cur -> cur.copy(categoryId = if (cur.categoryId == c.id) null else c.id) } },
                        label = { Text(c.name) },
                    )
                }
            }
        }
        // with several accounts: entries of one account (transfers from / to it too)
        if (accounts.size > 1) item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    FilterChip(
                        selected = f.accountId == null,
                        onClick = { vm.update { it.copy(accountId = null) } },
                        label = { Text(stringResource(R.string.history_any_account)) },
                    )
                }
                items(accounts, key = { it.id }) { a ->
                    FilterChip(
                        selected = f.accountId == a.id,
                        onClick = { vm.update { cur -> cur.copy(accountId = if (cur.accountId == a.id) null else a.id) } },
                        label = { Text(a.displayName) },
                    )
                }
            }
        }
        if (f != HistoryFilter()) item {
            TextButton(onClick = { vm.update { HistoryFilter() } }) { Text(stringResource(R.string.history_reset)) }
        }
        val r = result
        if (r == null) {
            item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            return@LazyColumn
        }
        item {
            Column {
                Text(
                    pluralStringResource(R.plurals.history_transactions, r.count, r.count),
                    style = MaterialTheme.typography.titleSmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (r.spending > 0) Text(stringResource(R.string.history_spent, formatVnd(r.spending)), color = ExpenseColor)
                    if (r.income > 0) Text(stringResource(R.string.history_received, formatVnd(r.income)), color = IncomeColor)
                }
                if (r.limited) {
                    Text(
                        stringResource(R.string.history_limited, r.count, r.items.size),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        if (r.items.isEmpty()) item { Text(stringResource(R.string.history_empty)) }
        items(r.items, key = { it.id }) { t ->
            TxnRow(t, t.categoryId?.let(catMap::get), onClick = { onOpenTxn(t.id) }, person = t.personId?.let(people::get), accounts = accountMap, bankLoans = bankLoans)
            HorizontalDivider()
        }
    }
}

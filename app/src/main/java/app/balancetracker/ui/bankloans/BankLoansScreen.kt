package app.balancetracker.ui.bankloans

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.balancetracker.AppContainer
import app.balancetracker.R
import app.balancetracker.data.LoanState
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.AddFab
import app.balancetracker.ui.components.BackTopBar
import app.balancetracker.ui.components.SectionCard
import app.balancetracker.ui.formatVnd
import app.balancetracker.ui.loans.LoanColor
import app.balancetracker.ui.rememberToday
import app.balancetracker.ui.whileSubscribed
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

class BankLoansViewModel(c: AppContainer) : ViewModel() {
    /** Open loans first, closed ones last; null while loading. */
    val loans: StateFlow<List<LoanState>?> = c.bankLoanStates.stateIn(viewModelScope, whileSubscribed, null)
}

/** Every bank loan: what is still owed and the next payment. */
@Composable
fun BankLoansScreen(onBack: () -> Unit, onOpen: (Long) -> Unit, onAdd: () -> Unit) {
    val vm = appViewModel { BankLoansViewModel(it) }
    val loans by vm.loans.collectAsStateWithLifecycle()
    val today = rememberToday()
    Scaffold(
        topBar = { BackTopBar(stringResource(R.string.bank_loans_title), onBack) },
        floatingActionButton = {
            val add = stringResource(R.string.bank_loans_add)
            AddFab(add, onClick = onAdd, text = add)
        },
    ) { padding ->
        val list = loans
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "intro") { Text(stringResource(R.string.bank_loans_intro), style = MaterialTheme.typography.bodySmall) }
            if (list.isEmpty()) {
                item(key = "empty") { Text(stringResource(R.string.bank_loans_empty), style = MaterialTheme.typography.bodyMedium) }
            } else {
                item(key = "total") {
                    SectionCard(stringResource(R.string.bank_loans_total_owed)) {
                        Text(
                            formatVnd(list.filter { !it.loan.closed }.sumOf { it.remaining }),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = LoanColor,
                        )
                    }
                }
            }
            items(list, key = { it.loan.id }) { s -> LoanStateCard(s, today, onClick = { onOpen(s.loan.id) }) }
        }
    }
}

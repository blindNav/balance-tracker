package app.balancetracker.ui.bankloans

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.balancetracker.AppContainer
import app.balancetracker.R
import app.balancetracker.data.Installment
import app.balancetracker.data.InstallmentStatus
import app.balancetracker.data.LoanState
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.BackTopBar
import app.balancetracker.ui.components.MoneyLine
import app.balancetracker.ui.components.SectionCard
import app.balancetracker.ui.formatDate
import app.balancetracker.ui.formatEpochDay
import app.balancetracker.ui.formatVnd
import app.balancetracker.ui.loans.LoanColor
import app.balancetracker.ui.rememberToday
import app.balancetracker.ui.whileSubscribed
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

class BankLoanViewModel(c: AppContainer, id: Long) : ViewModel() {
    /** [state] null = the loan no longer exists. */
    data class Loaded(val state: LoanState?)

    /** null while loading. */
    val loaded: StateFlow<Loaded?> = c.bankLoanStates
        .map { list -> Loaded(list.firstOrNull { it.loan.id == id }) }
        .stateIn(viewModelScope, whileSubscribed, null)
}

/** One loan: what is owed and paid, the next payment, the rates and every installment. */
@Composable
fun BankLoanScreen(id: Long, onBack: () -> Unit, onEdit: () -> Unit, onPay: (Int) -> Unit) {
    val vm = appViewModel { BankLoanViewModel(it, id) }
    val loaded by vm.loaded.collectAsStateWithLifecycle()
    val today = rememberToday()
    val s = loaded?.state
    // deleted (from the form): nothing to show
    LaunchedEffect(loaded) { if (loaded != null && s == null) onBack() }

    Scaffold(
        topBar = {
            BackTopBar(s?.loan?.name ?: stringResource(R.string.bank_loans_title), onBack) {
                if (s != null) {
                    IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.bank_loan_edit)) }
                }
            }
        },
    ) { padding ->
        if (s == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        val n = s.installments.size
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "summary") { SummaryCard(s) }
            val next = s.next
            if (next != null && !s.loan.closed) {
                item(key = "next") { NextCard(next, n, today, onPay = { onPay(next.no) }) }
            }
            item(key = "rates") { RatesCard(s, onEdit) }
            item(key = "schedule") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.bank_loan_schedule), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.bank_loan_estimate_note), style = MaterialTheme.typography.bodySmall)
                }
            }
            items(s.installments, key = { "i${it.no}" }) { i ->
                InstallmentRow(i, n, today, onClick = if (i.status == InstallmentStatus.BEFORE_TRACKING) null else ({ onPay(i.no) }))
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun SummaryCard(s: LoanState) {
    val l = s.loan
    SectionCard(stringResource(R.string.bank_loans_owed)) {
        Text(formatVnd(s.remaining), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, color = LoanColor)
        LinearProgressIndicator(progress = { s.progress }, drawStopIndicator = {}, modifier = Modifier.fillMaxWidth())
        val text = MaterialTheme.colorScheme.onSurface
        MoneyLine(stringResource(R.string.bank_loan_borrowed), l.principal, text)
        val opening = l.openingPrincipal
        val openingDay = l.openingEpochDay
        if (opening != null && openingDay != null) {
            MoneyLine(stringResource(R.string.bank_loan_owed_when_added, formatEpochDay(openingDay)), opening, text)
        }
        MoneyLine(stringResource(R.string.bank_loan_principal_paid), s.principalPaid, LoanColor)
        MoneyLine(stringResource(R.string.bank_loan_interest_paid), s.interestPaid, MaterialTheme.colorScheme.error)
        if (s.feesPaid > 0) MoneyLine(stringResource(R.string.bank_loan_fees_paid), s.feesPaid, MaterialTheme.colorScheme.error)
        MoneyLine(stringResource(R.string.bank_loan_interest_to_come), s.interestToCome, MaterialTheme.colorScheme.onSurfaceVariant)
        val details = listOfNotNull(
            l.lender.ifBlank { null },
            stringResource(l.method.label),
            stringResource(R.string.bank_loan_rate_now) + " " + rateLabel(s.rateOn(LocalDate.now())),
            s.payoff?.let { stringResource(R.string.bank_loan_payoff) + " " + formatDate(it) },
        )
        Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
        if (l.closed) Text(stringResource(R.string.bank_loans_closed), color = MaterialTheme.colorScheme.outline)
        l.note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun NextCard(next: Installment, n: Int, today: LocalDate, onPay: () -> Unit) {
    val late = next.due < today
    SectionCard(
        stringResource(R.string.bank_loan_installment, next.no, n) + " · " + formatDate(next.due),
        container = if (late) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Text(formatVnd(next.total), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(splitText(next), style = MaterialTheme.typography.bodySmall)
        if (late) Text(stringResource(R.string.status_overdue), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
        Button(onClick = onPay, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.bank_loan_record_payment)) }
    }
}

@Composable
private fun RatesCard(s: LoanState, onEdit: () -> Unit) {
    SectionCard(stringResource(R.string.bank_loan_rates_title)) {
        s.rates.forEach { r ->
            Row(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.bank_loan_rate_from, formatEpochDay(r.fromEpochDay)), Modifier.weight(1f))
                Text(rateLabel(r.annualRateBp), fontWeight = FontWeight.SemiBold)
            }
        }
        Row {
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onEdit) { Text(stringResource(R.string.bank_loan_change_rate)) }
        }
    }
}

@Composable
private fun InstallmentRow(i: Installment, n: Int, today: LocalDate, onClick: (() -> Unit)?) {
    val (status, color) = statusOf(i, today)
    val dim = i.status == InstallmentStatus.BEFORE_TRACKING
    ListItem(
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
        overlineContent = { Text(stringResource(R.string.bank_loan_installment, i.no, n)) },
        supportingContent = { Text(splitText(i), color = if (dim) MaterialTheme.colorScheme.outline else androidx.compose.ui.graphics.Color.Unspecified) },
        trailingContent = {
            Column(horizontalAlignment = Alignment.End) {
                Text(formatVnd(i.total), fontWeight = FontWeight.SemiBold, color = if (dim) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface)
                Text(status, color = color, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End)
            }
        },
    ) {
        Text(formatDate(i.due), color = if (dim) MaterialTheme.colorScheme.outline else androidx.compose.ui.graphics.Color.Unspecified)
    }
}

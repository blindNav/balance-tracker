package app.balancetracker.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.R
import app.balancetracker.data.db.Category
import app.balancetracker.data.stats.DayRow
import app.balancetracker.data.stats.MonthSummary
import app.balancetracker.ui.appLocale
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.CategoryBreakdown
import app.balancetracker.ui.components.ColorDot
import app.balancetracker.ui.components.PeriodPicker
import app.balancetracker.ui.components.SectionCard
import app.balancetracker.ui.formatCompact
import app.balancetracker.ui.formatEpochDay
import app.balancetracker.ui.formatVnd
import app.balancetracker.ui.loans.LoanColor
import app.balancetracker.ui.components.MoneyLine
import app.balancetracker.ui.components.tabContentPadding
import app.balancetracker.ui.rememberDateFormatter
import app.balancetracker.ui.rememberToday
import app.balancetracker.ui.theme.ExpenseColor
import app.balancetracker.ui.theme.IncomeColor
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle

/** Month sheet: header (Excel row 4), category totals (row 40), daily rows with running balance. */
@Composable
fun MonthTab(padding: PaddingValues, onOpenDay: (LocalDate) -> Unit) {
    val vm = appViewModel { StatsViewModel(it) }
    val month by vm.selectedMonth.collectAsStateWithLifecycle()
    val state by vm.month.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val startDay by vm.startEpochDay.collectAsStateWithLifecycle()
    val monthFmt = rememberDateFormatter(R.string.fmt_month_year)

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = tabContentPadding(padding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            PeriodPicker(
                label = monthFmt.format(month),
                onPrev = { vm.setMonth(month.minusMonths(1)) },
                onNext = { vm.setMonth(month.plusMonths(1)) },
            )
        }
        val s = state.summary
        when {
            !state.loaded -> item { Loading() }
            s == null -> item { BeforeStart(startDay) }
            else -> monthContent(s, categories, onOpenDay)
        }
    }
}

private fun LazyListScope.monthContent(s: MonthSummary, categories: Map<Long, Category>, onOpenDay: (LocalDate) -> Unit) {
    item {
        SectionCard(stringResource(R.string.stats_summary)) {
            MoneyLine(stringResource(R.string.stats_opening_balance), s.opening, MaterialTheme.colorScheme.onSurface)
            MoneyLine(stringResource(R.string.common_income), s.income, IncomeColor)
            MoneyLine(stringResource(R.string.common_spending), s.spending, ExpenseColor)
            MoneyLine(stringResource(R.string.stats_income_less_spending), s.net, MaterialTheme.colorScheme.onSurface)
            if (s.loanNet != 0L) MoneyLine(stringResource(R.string.common_lent_debt), s.loanNet, LoanColor)
            HorizontalDivider()
            MoneyLine(stringResource(R.string.stats_remaining_balance), s.closing, MaterialTheme.colorScheme.primary)
        }
    }
    item { MonthCalendar(s, onOpenDay) }
    item {
        CategoryBreakdown(
            stringResource(R.string.stats_spending_by_category),
            s.spendingByCategory, s.spending, categories, ExpenseColor,
            showBudgets = true,
        )
    }
    if (s.incomeByCategory.isNotEmpty()) {
        item { CategoryBreakdown(stringResource(R.string.stats_income_by_category), s.incomeByCategory, s.income, categories, IncomeColor) }
    }
    item { Text(stringResource(R.string.stats_daily), style = MaterialTheme.typography.titleMedium) }
    if (s.days.isEmpty()) item { Text(stringResource(R.string.stats_month_empty)) }
    items(s.days, key = { it.date.toEpochDay() }) { day -> DayItem(day, onOpenDay) }
}

/** Calendar with each day's spending; tap a day to see what was spent. */
@Composable
private fun MonthCalendar(s: MonthSummary, onOpenDay: (LocalDate) -> Unit) {
    val byDate = s.days.associateBy { it.date }
    val first = s.month.atDay(1)
    val blanks = first.dayOfWeek.value - 1 // Monday first
    val cells = List(blanks) { null } + (1..s.month.lengthOfMonth()).map { s.month.atDay(it) }
    val today = rememberToday()
    val locale = appLocale()
    // Short weekday names in the app language, Monday first ("Mon", "Tue", …)
    val weekdays = remember(locale) { DayOfWeek.entries.map { it.getDisplayName(TextStyle.SHORT, locale) } }
    SectionCard(stringResource(R.string.stats_calendar)) {
        Row(Modifier.fillMaxWidth()) {
            weekdays.forEach {
                Text(it, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
            }
        }
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { date ->
                    Box(Modifier.weight(1f)) { if (date != null) CalendarCell(date, byDate[date], date == today, onOpenDay) }
                }
                repeat(7 - week.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun CalendarCell(date: LocalDate, day: DayRow?, isToday: Boolean, onOpenDay: (LocalDate) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(2.dp)
            .clip(MaterialTheme.shapes.small)
            .background(if (isToday) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .clickable { onOpenDay(date) }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(date.dayOfMonth.toString(), style = MaterialTheme.typography.bodyMedium)
        Text(
            day?.spending?.takeIf { it > 0 }?.let { formatCompact(it) } ?: " ",
            style = MaterialTheme.typography.labelSmall,
            color = ExpenseColor,
            maxLines = 1,
        )
        if (day != null && day.income > 0) {
            Text("+" + formatCompact(day.income), style = MaterialTheme.typography.labelSmall, color = IncomeColor, maxLines = 1)
        }
    }
}

@Composable
private fun DayItem(day: DayRow, onOpenDay: (LocalDate) -> Unit) {
    val dayFmt = rememberDateFormatter(R.string.fmt_day_short)
    Column {
        ListItem(
            modifier = Modifier.clickable { onOpenDay(day.date) },
            supportingContent = {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (day.income > 0) Text("+" + formatVnd(day.income), color = IncomeColor)
                    if (day.spending > 0) Text("-" + formatVnd(day.spending), color = ExpenseColor)
                    if (day.loanNet != 0L) Text((if (day.loanNet > 0) "+" else "") + formatVnd(day.loanNet), color = LoanColor)
                }
            },
            trailingContent = {
                Column(horizontalAlignment = Alignment.End) {
                    Text(formatVnd(day.balance), fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.stats_day_balance), style = MaterialTheme.typography.labelSmall)
                }
            },
        ) {
            val n = day.transactions.size
            Text(dayFmt.format(day.date) + "  ·  " + pluralStringResource(R.plurals.stats_day_items, n, n))
        }
        HorizontalDivider()
    }
}

/** Summary sheet: year totals, 12 months, spending by category for the year. */
@Composable
fun YearTab(padding: PaddingValues, onOpenMonth: (YearMonth) -> Unit) {
    val vm = appViewModel { StatsViewModel(it) }
    val year by vm.selectedYear.collectAsStateWithLifecycle()
    val state by vm.year.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val startDay by vm.startEpochDay.collectAsStateWithLifecycle()
    val monthFmt = rememberDateFormatter(R.string.fmt_month_year)

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = tabContentPadding(padding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { PeriodPicker(year.toString(), onPrev = { vm.setYear(year - 1) }, onNext = { vm.setYear(year + 1) }) }
        val y = state.summary
        when {
            !state.loaded -> item { Loading() }
            y == null || y.opening == null -> item { BeforeStart(startDay) }
            else -> {
                item {
                    SectionCard(stringResource(R.string.stats_year_title, year)) {
                        MoneyLine(stringResource(R.string.stats_opening_balance), y.opening!!, MaterialTheme.colorScheme.onSurface)
                        MoneyLine(stringResource(R.string.stats_total_income), y.income, IncomeColor)
                        MoneyLine(stringResource(R.string.stats_total_spending), y.spending, ExpenseColor)
                        MoneyLine(stringResource(R.string.stats_income_less_spending), y.net, MaterialTheme.colorScheme.onSurface)
                        if (y.loanNet != 0L) MoneyLine(stringResource(R.string.common_lent_debt), y.loanNet, LoanColor)
                        HorizontalDivider()
                        MoneyLine(stringResource(R.string.stats_closing_balance), y.closing!!, MaterialTheme.colorScheme.primary)
                    }
                }
                item { Text(stringResource(R.string.stats_months), style = MaterialTheme.typography.titleMedium) }
                items(y.months.filterNotNull(), key = { it.month.monthValue }) { m ->
                    ListItem(
                        modifier = Modifier.clickable { onOpenMonth(m.month) },
                        supportingContent = {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("+" + formatVnd(m.income), color = IncomeColor)
                                Text("-" + formatVnd(m.spending), color = ExpenseColor)
                            }
                        },
                        trailingContent = {
                            Column(horizontalAlignment = Alignment.End) {
                                Text(formatVnd(m.closing), fontWeight = FontWeight.SemiBold)
                                Text(stringResource(R.string.stats_month_closing), style = MaterialTheme.typography.labelSmall)
                            }
                        },
                    ) { Text(monthFmt.format(m.month)) }
                    HorizontalDivider()
                }
                item { CategoryBreakdown(stringResource(R.string.stats_spending_by_category), y.spendingByCategory, y.spending, categories, ExpenseColor) }
                if (y.incomeByCategory.isNotEmpty()) {
                    item { CategoryBreakdown(stringResource(R.string.stats_income_by_category), y.incomeByCategory, y.income, categories, IncomeColor) }
                }
            }
        }
    }
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
private fun BeforeStart(startEpochDay: Long?) {
    Text(
        startEpochDay?.let { stringResource(R.string.stats_before_start_with_date, formatEpochDay(it)) }
            ?: stringResource(R.string.stats_before_start),
        style = MaterialTheme.typography.bodyMedium,
    )
}

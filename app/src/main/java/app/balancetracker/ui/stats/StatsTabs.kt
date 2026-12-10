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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.data.db.Category
import app.balancetracker.data.stats.DayRow
import app.balancetracker.data.stats.MonthSummary
import app.balancetracker.ui.StatsViewModel
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.SectionCard
import app.balancetracker.ui.formatCompact
import app.balancetracker.ui.formatEpochDay
import app.balancetracker.ui.formatVnd
import app.balancetracker.ui.home.MoneyLine
import app.balancetracker.ui.home.tabContentPadding
import app.balancetracker.ui.rememberToday
import app.balancetracker.ui.theme.ExpenseColor
import app.balancetracker.ui.theme.IncomeColor
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val monthFmt = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
private val dayFmt = DateTimeFormatter.ofPattern("EEE dd/MM", Locale.ENGLISH)

/** Month sheet: header (Excel row 4), category totals (row 40), daily rows with running balance. */
@Composable
fun MonthTab(padding: PaddingValues, onOpenDay: (LocalDate) -> Unit) {
    val vm = appViewModel { StatsViewModel(it) }
    val month by vm.selectedMonth.collectAsStateWithLifecycle()
    val state by vm.month.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val startDay by vm.startEpochDay.collectAsStateWithLifecycle()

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
        SectionCard("Summary") {
            MoneyLine("Opening balance", s.opening, MaterialTheme.colorScheme.onSurface)
            MoneyLine("Income", s.income, IncomeColor)
            MoneyLine("Spending", s.spending, ExpenseColor)
            MoneyLine("Income less spending", s.net, MaterialTheme.colorScheme.onSurface)
            HorizontalDivider()
            MoneyLine("Remaining balance", s.closing, MaterialTheme.colorScheme.primary)
        }
    }
    item { MonthCalendar(s, onOpenDay) }
    item {
        CategoryBreakdown("Spending by category", s.spendingByCategory, s.spending, categories, ExpenseColor, showBudgets = true)
    }
    if (s.incomeByCategory.isNotEmpty()) {
        item { CategoryBreakdown("Income by category", s.incomeByCategory, s.income, categories, IncomeColor) }
    }
    item { Text("Daily", style = MaterialTheme.typography.titleMedium) }
    if (s.days.isEmpty()) item { Text("No transactions this month.") }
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
    SectionCard("Calendar") {
        Row(Modifier.fillMaxWidth()) {
            listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEach {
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
    Column {
        ListItem(
            modifier = Modifier.clickable { onOpenDay(day.date) },
            supportingContent = {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (day.income > 0) Text("+" + formatVnd(day.income), color = IncomeColor)
                    if (day.spending > 0) Text("-" + formatVnd(day.spending), color = ExpenseColor)
                }
            },
            trailingContent = {
                Column(horizontalAlignment = Alignment.End) {
                    Text(formatVnd(day.balance), fontWeight = FontWeight.SemiBold)
                    Text("balance", style = MaterialTheme.typography.labelSmall)
                }
            },
        ) { Text(dayFmt.format(day.date) + "  ·  ${day.transactions.size} item" + if (day.transactions.size > 1) "s" else "") }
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
                    SectionCard("Year $year") {
                        MoneyLine("Opening balance", y.opening!!, MaterialTheme.colorScheme.onSurface)
                        MoneyLine("Total income", y.income, IncomeColor)
                        MoneyLine("Total spending", y.spending, ExpenseColor)
                        MoneyLine("Income less spending", y.net, MaterialTheme.colorScheme.onSurface)
                        HorizontalDivider()
                        MoneyLine("Closing balance", y.closing!!, MaterialTheme.colorScheme.primary)
                    }
                }
                item { Text("Months", style = MaterialTheme.typography.titleMedium) }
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
                                Text("closing", style = MaterialTheme.typography.labelSmall)
                            }
                        },
                    ) { Text(monthFmt.format(m.month)) }
                    HorizontalDivider()
                }
                item { CategoryBreakdown("Spending by category", y.spendingByCategory, y.spending, categories, ExpenseColor) }
                if (y.incomeByCategory.isNotEmpty()) {
                    item { CategoryBreakdown("Income by category", y.incomeByCategory, y.income, categories, IncomeColor) }
                }
            }
        }
    }
}

@Composable
fun CategoryBreakdown(
    title: String,
    totals: Map<Long?, Long>,
    sum: Long,
    categories: Map<Long, Category>,
    barColor: Color,
    /** Month view: compare each category with its monthly budget. */
    showBudgets: Boolean = false,
) {
    SectionCard(title) {
        if (totals.isEmpty()) {
            Text("Nothing yet.")
            return@SectionCard
        }
        totals.entries.sortedByDescending { it.value }.forEach { (id, total) ->
            val c = id?.let(categories::get)
            val share = if (sum > 0) total.toFloat() / sum else 0f
            val budget = c?.monthlyBudget?.takeIf { showBudgets }
            val used = budget?.let { total.toFloat() / it }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(c?.let { Color(it.color) } ?: Color.Gray, CircleShape))
                    Text(c?.name ?: "No category", Modifier.weight(1f).padding(start = 8.dp))
                    Text("${(share * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                    Text(formatVnd(total), Modifier.padding(start = 12.dp), fontWeight = FontWeight.SemiBold)
                }
                LinearProgressIndicator(
                    progress = { (used ?: share).coerceIn(0f, 1f) },
                    color = when {
                        used != null && used > 1f -> MaterialTheme.colorScheme.error
                        else -> c?.let { Color(it.color) } ?: barColor
                    },
                    drawStopIndicator = {},
                    modifier = Modifier.fillMaxWidth(),
                )
                if (budget != null) {
                    Text(
                        "${((used ?: 0f) * 100).toInt()}% of budget ${formatVnd(budget)}" +
                            if (total > budget) " — over by ${formatVnd(total - budget)}" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (total > budget) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
fun PeriodPicker(label: String, onPrev: () -> Unit, onNext: () -> Unit, onLabelClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPrev) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous") }
        Text(
            label,
            Modifier.weight(1f).then(if (onLabelClick != null) Modifier.clickable(onClick = onLabelClick) else Modifier),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            color = if (onLabelClick != null) MaterialTheme.colorScheme.primary else Color.Unspecified,
        )
        IconButton(onClick = onNext) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next") }
    }
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
private fun BeforeStart(startEpochDay: Long?) {
    Text(
        "Before your starting date" + (startEpochDay?.let { " (${formatEpochDay(it)})" } ?: "") +
            ". Nothing is counted for this period.",
        style = MaterialTheme.typography.bodyMedium,
    )
}

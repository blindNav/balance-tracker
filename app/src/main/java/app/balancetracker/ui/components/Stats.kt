package app.balancetracker.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.balancetracker.R
import app.balancetracker.data.db.Category
import app.balancetracker.ui.formatVnd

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
            Text(stringResource(R.string.comp_nothing_yet))
            return@SectionCard
        }
        totals.entries.sortedByDescending { it.value }.forEach { (id, total) ->
            val c = id?.let(categories::get)
            val share = if (sum > 0) total.toFloat() / sum else 0f
            val budget = c?.monthlyBudget?.takeIf { showBudgets }
            val used = budget?.let { total.toFloat() / it }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ColorDot(c?.color, size = 10.dp)
                    Text(c?.name ?: stringResource(R.string.common_no_category), Modifier.weight(1f).padding(start = 8.dp))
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
                    val percent = ((used ?: 0f) * 100).toInt()
                    Text(
                        if (total > budget) {
                            stringResource(R.string.comp_budget_used_over, percent, formatVnd(budget), formatVnd(total - budget))
                        } else {
                            stringResource(R.string.comp_budget_used, percent, formatVnd(budget))
                        },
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
        IconButton(onClick = onPrev) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.common_previous))
        }
        Text(
            label,
            Modifier.weight(1f).then(if (onLabelClick != null) Modifier.clickable(role = Role.Button, onClick = onLabelClick) else Modifier),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            color = if (onLabelClick != null) MaterialTheme.colorScheme.primary else Color.Unspecified,
        )
        IconButton(onClick = onNext) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.common_next))
        }
    }
}

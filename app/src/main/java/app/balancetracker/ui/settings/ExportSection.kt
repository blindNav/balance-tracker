package app.balancetracker.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.balancetracker.AppContainer
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.SectionCard
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate

class ExportViewModel(private val c: AppContainer) : ViewModel() {
    private val _year = MutableStateFlow(LocalDate.now().year)
    val year: StateFlow<Int> = _year.asStateFlow()
    fun setYear(y: Int) { _year.value = y }

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun exportYear(uri: Uri) = run("Excel file") { "${c.export.exportYear(uri, year.value)} transactions of ${year.value}" }
    fun exportCsv(uri: Uri) = run("CSV file") { "${c.export.exportCsv(uri)} transactions" }

    private fun run(what: String, block: suspend () -> String) = viewModelScope.launch {
        _busy.value = true
        _message.value = runCatching { block() }.fold(
            onSuccess = { "Saved $what: $it." },
            onFailure = { "Export failed: ${it.message ?: it.javaClass.simpleName}" },
        )
        _busy.value = false
    }
}

/** Settings card: one year as an Excel workbook like the original file, or everything as CSV. */
@Composable
fun ExportSection() {
    val vm = appViewModel { ExportViewModel(it) }
    val year by vm.year.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val xlsx = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    ) { uri -> uri?.let(vm::exportYear) }
    val csv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> uri?.let(vm::exportCsv) }

    SectionCard("Export") {
        Text(
            "Excel: same layout as Personal_Balance_Tracker.xlsx (Summary + one sheet per month, with formulas) " +
                "plus a list of transactions. CSV: every transaction.",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.setYear(year - 1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous year") }
            Text("$year", style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = { vm.setYear(year + 1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next year") }
            Button(enabled = !busy, onClick = { xlsx.launch("balance-tracker-$year.xlsx") }) { Text("Excel (.xlsx)") }
        }
        OutlinedButton(enabled = !busy, onClick = { csv.launch("balance-tracker-transactions.csv") }) { Text("All transactions (.csv)") }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        message?.let { Text(it) }
    }
}

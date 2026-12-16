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
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.balancetracker.AppContainer
import app.balancetracker.R
import app.balancetracker.ui.UiText
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.asString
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
    private val _message = MutableStateFlow<UiText?>(null)

    /** Result of the last export; turned into words on screen. */
    val message: StateFlow<UiText?> = _message.asStateFlow()

    fun exportYear(uri: Uri) = runExport {
        val y = year.value
        val count = c.export.exportYear(uri, y)
        UiText.plural(R.plurals.settings_export_saved_xlsx, count, count, y)
    }

    fun exportCsv(uri: Uri) = runExport {
        val count = c.export.exportCsv(uri)
        UiText.plural(R.plurals.settings_export_saved_csv, count)
    }

    /** Runs one export; [block] returns the "saved" message. A failure shows the technical detail as is. */
    private fun runExport(block: suspend () -> UiText) = viewModelScope.launch {
        _busy.value = true
        _message.value = runCatching { block() }.getOrElse {
            UiText.res(R.string.settings_export_failed, UiText.Raw(it.message ?: it.javaClass.simpleName))
        }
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

    SectionCard(stringResource(R.string.settings_export_title)) {
        Text(
            stringResource(R.string.settings_export_info),
            style = MaterialTheme.typography.bodySmall,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.setYear(year - 1) }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.settings_export_previous_year))
            }
            Text("$year", style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = { vm.setYear(year + 1) }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.settings_export_next_year))
            }
            Button(enabled = !busy, onClick = { xlsx.launch("balance-tracker-$year.xlsx") }) {
                Text(stringResource(R.string.settings_export_xlsx_button))
            }
        }
        OutlinedButton(enabled = !busy, onClick = { csv.launch("balance-tracker-transactions.csv") }) {
            Text(stringResource(R.string.settings_export_csv_button))
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        message?.let { Text(it.asString()) }
    }
}

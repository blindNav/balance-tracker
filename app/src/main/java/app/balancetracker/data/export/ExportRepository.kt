package app.balancetracker.data.export

import android.content.Context
import android.net.Uri
import app.balancetracker.data.SettingsStore
import app.balancetracker.data.db.AppDatabase
import app.balancetracker.data.stats.BalanceCalculator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.time.LocalDate
import java.time.ZoneId

/** Writes exports to a file the user picked (Downloads, Google Drive, …). */
class ExportRepository(
    private val context: Context,
    private val db: AppDatabase,
    private val settings: SettingsStore,
) {
    /** Returns the number of transactions in that year. */
    suspend fun exportYear(uri: Uri, year: Int): Int = withContext(Dispatchers.IO) {
        val s = settings.settings.first()
        val zone = ZoneId.systemDefault()
        val all = db.txnDao().getAll()
        val calc = BalanceCalculator(s.initialBalance ?: 0, LocalDate.ofEpochDay(s.initialBalanceEpochDay), zone)
        val from = LocalDate.of(year, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val to = LocalDate.of(year + 1, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val yearTx = all.filter { it.timestamp in from until to }
        val wb = ExcelExport.build(year, calc.year(year, all), db.categoryDao().getAll(), yearTx, s.currency, zone)
        open(uri).use { wb.write(it) }
        yearTx.size
    }

    suspend fun exportCsv(uri: Uri): Int = withContext(Dispatchers.IO) {
        val all = db.txnDao().getAll()
        val text = CsvExport.build(all, db.categoryDao().getAll(), ZoneId.systemDefault())
        open(uri).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        all.size
    }

    private fun open(uri: Uri) =
        (runCatching { context.contentResolver.openOutputStream(uri, "wt") }.getOrNull() ?: context.contentResolver.openOutputStream(uri, "w"))
            ?: throw FileNotFoundException("Cannot open $uri")
}

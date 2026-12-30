package app.balancetracker.data.export

import android.content.Context
import android.net.Uri
import app.balancetracker.data.SettingsStore
import app.balancetracker.data.db.AppDatabase
import app.balancetracker.data.stats.BalanceCalculator
import app.balancetracker.data.stats.StatsRepository
import app.balancetracker.ui.Languages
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
    private val stats: StatsRepository,
) {
    /** Returns the number of transactions in that year. */
    suspend fun exportYear(uri: Uri, year: Int): Int = withContext(Dispatchers.IO) {
        val s = settings.settings.first()
        val zone = ZoneId.systemDefault()
        // Starting balance of every account: the main one's (settings) + the others'.
        val calc = BalanceCalculator((s.initialBalance ?: 0) + db.accountDao().initialSum(), LocalDate.ofEpochDay(s.initialBalanceEpochDay), zone)
        // Every row of the year (own transfers and days before the start date too) + the opening balance.
        val data = stats.load(calc.yearRange(year))
        val labels = exportLabels(Languages.localized(context, s.language))
        val wb = ExcelExport.build(
            year, calc.year(year, data), db.categoryDao().getAll(), data.rows, s.currency, zone, db.personDao().getAll(), labels,
            accounts = db.accountDao().getAll(),
            bankLoans = db.bankLoanDao().getAll(),
        )
        open(uri).use { wb.write(it) }
        data.rows.size
    }

    suspend fun exportCsv(uri: Uri): Int = withContext(Dispatchers.IO) {
        val all = db.txnDao().getAll()
        val zone = ZoneId.systemDefault()
        val labels = exportLabels(Languages.localized(context, settings.settings.first().language))
        val text = CsvExport.build(
            all, db.categoryDao().getAll(), zone, db.personDao().getAll(), labels, db.accountDao().getAll(), db.bankLoanDao().getAll(),
            countedFromMillis = settings.balanceStart.first().countedFrom(Long.MIN_VALUE, zone),
        )
        open(uri).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        all.size
    }

    private fun open(uri: Uri) =
        (runCatching { context.contentResolver.openOutputStream(uri, "wt") }.getOrNull() ?: context.contentResolver.openOutputStream(uri, "w"))
            ?: throw FileNotFoundException("Cannot open $uri")
}

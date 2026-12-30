package app.balancetracker.data.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.room.withTransaction
import app.balancetracker.data.BalanceStart
import app.balancetracker.data.SettingsStore
import app.balancetracker.data.db.Account
import app.balancetracker.data.db.AppDatabase
import app.balancetracker.data.db.MAIN_ACCOUNT_ID
import app.balancetracker.data.recalculateBalances
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException

/**
 * Backup to a file the user picks with the system file picker (Storage Access Framework).
 * Picking a place in Google Drive makes the Drive app upload the file — this app needs no
 * internet permission and no Google sign-in.
 */
class BackupRepository(
    private val context: Context,
    private val db: AppDatabase,
    private val settings: SettingsStore,
    private val appVersion: String,
) {
    private val mutex = Mutex()

    /** Keep access to the picked file across restarts so "Back up now" can rewrite it. */
    fun rememberAccess(uri: Uri): Boolean = try {
        context.contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        true
    } catch (_: SecurityException) {
        false // provider does not offer lasting access; the file is still written this time
    }

    suspend fun snapshot(): BackupData = withContext(Dispatchers.IO) {
        val s = settings.settings.first()
        db.withTransaction {
            BackupData(
                exportedAt = System.currentTimeMillis(),
                appVersion = appVersion,
                currency = s.currency,
                initialBalance = s.initialBalance,
                initialBalanceEpochDay = s.initialBalanceEpochDay,
                categories = db.categoryDao().getAll(),
                transactions = db.txnDao().getAll(),
                recurring = db.recurringDao().getAll(),
                people = db.personDao().getAll(),
                accounts = db.accountDao().getAll(),
                bankLoans = db.bankLoanDao().getAll(),
                bankLoanRates = db.bankLoanDao().getAllRates(),
            )
        }
    }

    /** Overwrites [uri] with a fresh backup. Throws if the file can no longer be written. */
    suspend fun backupTo(uri: Uri): BackupData = mutex.withLock { write(uri) }

    /**
     * [backupTo] for auto backup: does nothing while [app.balancetracker.data.AppSettings.backupPaused].
     * Checked under the lock, so a write that was waiting for a restore to finish is dropped too.
     */
    suspend fun autoBackupTo(uri: Uri) {
        mutex.withLock { if (!settings.settings.first().backupPaused) write(uri) }
    }

    private suspend fun write(uri: Uri): BackupData {
        val data = snapshot()
        val bytes = BackupCodec.encode(data).toByteArray(Charsets.UTF_8)
        withContext(Dispatchers.IO) {
            val out = try {
                context.contentResolver.openOutputStream(uri, "wt")
            } catch (_: IllegalArgumentException) {
                // some providers do not support "truncate"; trailing old bytes are ignored on restore
                context.contentResolver.openOutputStream(uri, "w")
            } catch (_: UnsupportedOperationException) {
                context.contentResolver.openOutputStream(uri, "w")
            } ?: throw FileNotFoundException("Cannot open $uri")
            out.use { it.write(bytes) }
        }
        settings.setLastBackup(data.exportedAt)
        return data
    }

    suspend fun read(uri: Uri): BackupData = withContext(Dispatchers.IO) {
        val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw FileNotFoundException("Cannot open $uri")
        BackupCodec.decode(text)
    }

    /**
     * Replaces ALL data in the app with [data]; once started it runs to the end. Auto backup is paused
     * first, so the current backup file keeps what it has. [onReplaced] runs as soon as the old data is
     * gone (not when the restore failed and nothing changed).
     */
    suspend fun restore(data: BackupData, onReplaced: () -> Unit = {}) = withContext(NonCancellable + Dispatchers.IO) {
        mutex.withLock {
            val wasPaused = settings.settings.first().backupPaused
            settings.setBackupPaused(true)
            try {
                replaceAll(data)
            } catch (e: Exception) {
                settings.setBackupPaused(wasPaused) // rolled back: the file still belongs to this data
                throw e
            }
            onReplaced()
            settings.restore(data.currency, data.initialBalance, data.initialBalanceEpochDay)
        }
    }

    private suspend fun replaceAll(data: BackupData) = db.withTransaction {
        db.recurringDao().deleteAll()
        db.txnDao().deleteAll()
        db.bankLoanDao().deleteAllRates()
        db.bankLoanDao().deleteAll()
        db.categoryDao().deleteAll()
        db.personDao().deleteAll()
        db.accountDao().deleteAll()
        db.categoryDao().insertAllKeepIds(data.categories)
        db.personDao().insertAllKeepIds(data.people)
        db.accountDao().insertAllKeepIds(data.accounts)
        // a file from before accounts has none: everything belongs to the main account
        db.accountDao().insertIfMissing(Account(id = MAIN_ACCOUNT_ID, name = ""))
        db.bankLoanDao().insertAllKeepIds(data.bankLoans)
        db.bankLoanDao().insertRates(data.bankLoanRates)
        db.txnDao().insertAll(data.transactions)
        db.recalculateBalances(BalanceStart(data.initialBalance, data.initialBalanceEpochDay))
        db.recurringDao().insertAll(data.recurring)
    }
}

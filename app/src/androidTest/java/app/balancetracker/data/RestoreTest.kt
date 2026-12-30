package app.balancetracker.data

import android.database.sqlite.SQLiteConstraintException
import android.net.Uri
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.balancetracker.appContainer
import app.balancetracker.data.backup.AutoBackup
import app.balancetracker.data.backup.BackupCodec
import app.balancetracker.data.backup.BackupData
import app.balancetracker.data.db.Recurring
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import app.balancetracker.data.recurring.monthIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.YearMonth

/** Restoring a backup in the running app: auto backup, a pending Undo and repeating entries. Wipes the app's data: emulator only. */
@RunWith(AndroidJUnit4::class)
class RestoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val c = context.appContainer
    private val fileA = File(context.cacheDir, "backup-a.json")
    private val uriA = Uri.fromFile(fileA)

    private fun spending(id: Long, amount: Long) = Txn(id, amount, TxType.EXPENSE, 1_000 + id, null)

    /** Another ledger, with rows [ids]. */
    private fun other(vararg ids: Long) =
        BackupData(1, "test", "VND", 9_000, 0, emptyList(), ids.map { spending(it, 100 + it) })

    private suspend fun rows() = c.db.txnDao().getAll().map { it.id to it.amount }

    private suspend fun reset() {
        c.settingsStore.clearAll()
        c.db.clearAllTables()
        c.accountsRepo.ensureMain()
        c.lastDeleted.value = null
    }

    @Before
    fun setUp() = runBlocking {
        assumeTrue("Wipes app data: emulator only", Build.FINGERPRINT.contains("generic") || Build.HARDWARE.contains("ranchu"))
        reset()
        c.settingsStore.setInitialBalance(50_000, 0)
        c.transactions.save(spending(0, 500))
    }

    @After
    fun tearDown() = runBlocking {
        reset()
        fileA.delete()
        Unit
    }

    private suspend fun autoBackupToA() {
        c.settingsStore.setBackupUri(uriA.toString())
        c.settingsStore.setAutoBackup(true)
        c.backup.backupTo(uriA)
        delay(300) // auto backup follows the settings
    }

    private suspend fun waitPastAutoBackup() = delay(AutoBackup.DEBOUNCE_MS + 1_500)

    @Test
    fun the_backup_file_keeps_the_old_data_until_the_user_backs_up_again() = runBlocking {
        autoBackupToA()
        val before = fileA.readText()
        c.transactions.save(spending(0, 600)) // its backup is still waiting when the restore starts
        c.restoreBackup(other(1, 2))
        waitPastAutoBackup()
        assertEquals(before, fileA.readText())
        c.transactions.save(spending(0, 700))
        waitPastAutoBackup()
        assertEquals("changes after the restore do not reach it either", before, fileA.readText())
        assertTrue(c.settingsStore.settings.first().backupPaused)

        c.backup.backupTo(uriA) // "Back up now"
        assertEquals(3, BackupCodec.decode(fileA.readText()).transactions.size)
        c.transactions.save(spending(0, 800))
        waitPastAutoBackup()
        assertEquals("auto backup goes on", 4, BackupCodec.decode(fileA.readText()).transactions.size)
    }

    @Test
    fun a_failed_restore_changes_nothing_and_auto_backup_goes_on() = runBlocking {
        autoBackupToA()
        c.transactions.save(spending(0, 600))
        val deleted = spending(9, 900)
        c.lastDeleted.value = deleted
        val old = rows()
        val broken = other(1).let { it.copy(transactions = it.transactions + it.transactions) } // the same id twice
        assertThrows(SQLiteConstraintException::class.java) { runBlocking { c.restoreBackup(broken) } }
        assertEquals(old, rows())
        assertEquals(50_000L, c.settingsStore.settings.first().initialBalance)
        assertFalse(c.settingsStore.settings.first().backupPaused)
        assertEquals("can still be undone", deleted, c.lastDeleted.value)
        waitPastAutoBackup()
        assertEquals("the waiting backup is written", 2, BackupCodec.decode(fileA.readText()).transactions.size)
    }

    @Test
    fun undo_from_before_a_restore_does_nothing() = runBlocking {
        for (restored in listOf(other(1, 2), other(5, 6))) { // with the deleted row's id, and without it
            reset()
            c.transactions.save(spending(0, 500))
            val deleted = c.db.txnDao().getAll().single()
            c.deleteWithUndo(deleted)
            c.restoreBackup(restored)
            assertEquals(null, c.lastDeleted.value)
            c.undoDelete(deleted).join()
            assertEquals(restored.transactions.map { it.id to it.amount }, rows())
        }
    }

    /** "Undo" tapped at the moment of the restore: it runs before (and is replaced) or not at all. */
    @Test
    fun undo_at_the_same_time_as_a_restore_never_reaches_the_new_data() = runBlocking {
        repeat(20) {
            reset()
            c.transactions.save(spending(0, 500))
            val deleted = c.db.txnDao().getAll().single()
            c.deleteWithUndo(deleted)
            val restore = async(Dispatchers.Default) { c.restoreBackup(other(5, 6)) }
            c.undoDelete(deleted).join()
            restore.await()
            assertEquals(listOf(5L to 105L, 6L to 106L), rows())
        }
    }

    @Test
    fun repeating_entries_are_up_to_date_right_after_a_restore() = runBlocking {
        val month = YearMonth.now().monthIndex()
        val rent = Recurring(3, 1_000, TxType.EXPENSE, null, "Rent", dayOfMonth = 1, startMonth = month - 5, lastAddedMonth = month - 2)
        c.restoreBackup(other(1).copy(recurring = listOf(rent)))
        val added = c.db.txnDao().getAll().filter { it.note == "Rent" }
        assertEquals(listOf(9_000L - 101 - 1_000, 9_000L - 101 - 2_000), added.map { it.balanceAfter })
        c.onForeground()
        c.applyRecurring().join()
        assertEquals(3, rows().size)
        withTimeout(5_000) { c.balanceStart.first { it.initialBalance == 9_000L } }
        Unit
    }
}

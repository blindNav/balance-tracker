package app.balancetracker

import androidx.core.net.toUri
import android.app.Application
import android.content.Context
import app.balancetracker.data.SeedCategories
import app.balancetracker.data.SettingsStore
import app.balancetracker.data.Today
import app.balancetracker.data.backup.BackupCodec
import app.balancetracker.data.backup.BackupRepository
import app.balancetracker.data.db.Txn
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.merge
import app.balancetracker.data.export.ExportRepository
import app.balancetracker.data.db.AppDatabase
import app.balancetracker.update.UpdateChecker
import app.balancetracker.update.UpdateResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.room.withTransaction
import app.balancetracker.data.recurring.RecurringPlanner
import app.balancetracker.reminder.Reminder
import java.time.LocalDate
import java.time.ZoneId

/** Manual dependency container — small app, no DI framework needed. */
class AppContainer(private val context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db: AppDatabase = AppDatabase.build(context)
    val settingsStore = SettingsStore(context)
    val appVersion: String = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
    val backup = BackupRepository(context.applicationContext, db, settingsStore, appVersion)
    val export = ExportRepository(context.applicationContext, db, settingsStore)

    val updateChecker = UpdateChecker(appVersion)

    /** Today's date for every screen; see [onForeground]. */
    val today = Today()

    /** The transaction deleted last, until its "Undo" message has been shown; null = nothing to undo. */
    val lastDeleted = MutableStateFlow<Txn?>(null)

    /** Result of the last update check in this app session; null = not checked yet. */
    val updateResult = MutableStateFlow<UpdateResult?>(null)
    val updateChecking = MutableStateFlow(false)

    /** Last auto-backup failure, shown in Settings; null = OK. */
    val autoBackupError = MutableStateFlow<String?>(null)

    init {
        appScope.launch(Dispatchers.IO) {
            val dao = db.categoryDao()
            if (dao.count() == 0) dao.insertAll(SeedCategories.all)
            applyRecurringNow()
        }
        startAutoBackup()
        keepReminderScheduled()
    }

    /** Re-arm (or cancel) the daily reminder whenever its settings change, and on app start. */
    private fun keepReminderScheduled() = appScope.launch {
        settingsStore.settings
            .map { Triple(it.reminderEnabled, it.reminderMinutes, it) }
            .distinctUntilChanged { a, b -> a.first == b.first && a.second == b.second }
            .collect { (_, _, s) -> Reminder.schedule(context, s) }
    }

    private val recurringMutex = Mutex()

    /** Adds every repeating transaction that is due up to today (safe to call often). Returns how many. */
    suspend fun applyRecurringNow(): Int = recurringMutex.withLock {
        val today = LocalDate.now()
        val zone = ZoneId.systemDefault()
        var added = 0
        db.withTransaction {
            for (r in db.recurringDao().getActive()) {
                val due = RecurringPlanner.due(r, today, zone)
                if (due.transactions.isEmpty()) continue
                db.txnDao().insertAll(due.transactions)
                db.recurringDao().update(r.copy(lastAddedMonth = due.lastAddedMonth))
                added += due.transactions.size
            }
        }
        added
    }

    fun applyRecurring() = appScope.launch(Dispatchers.IO) { applyRecurringNow() }

    /**
     * The app came (back) to the foreground. The process may have been alive since yesterday:
     * move "today" forward and add repeating transactions that became due meanwhile.
     */
    fun onForeground() {
        today.refresh()
        applyRecurring()
    }

    /** Deletes [txn] and keeps it for [undoDelete]. */
    suspend fun deleteWithUndo(txn: Txn) {
        db.txnDao().delete(txn)
        lastDeleted.value = txn
    }

    /** Puts a deleted transaction back, with its old id. Does nothing if it is no longer the last one deleted. */
    fun undoDelete(txn: Txn) {
        if (lastDeleted.compareAndSet(txn, null)) appScope.launch(Dispatchers.IO) { db.txnDao().insert(txn) }
    }

    /** The "Undo" message for [txn] went away unused. */
    fun forgetDeleted(txn: Txn) {
        lastDeleted.compareAndSet(txn, null)
    }

    /** Manual check (Settings button). */
    fun checkForUpdates() = appScope.launch { runCheck() }

    /** On app open: at most once a day, only if the user did not turn it off. */
    fun autoCheckForUpdates() = appScope.launch {
        val s = settingsStore.settings.first()
        if (s.autoUpdateCheck && System.currentTimeMillis() - s.lastUpdateCheckMillis > 24 * 60 * 60 * 1000L) runCheck()
    }

    private val checkMutex = Mutex()

    private suspend fun runCheck() {
        if (!checkMutex.tryLock()) return // a check is already running
        try {
            updateChecking.value = true
            val result = updateChecker.check()
            updateResult.value = result
            if (result !is UpdateResult.Failed) settingsStore.setLastUpdateCheck(System.currentTimeMillis())
        } finally {
            updateChecking.value = false
            checkMutex.unlock()
        }
    }

    /**
     * While the app is running: rewrite the backup file 3 s after the last change to anything the
     * file stores (every table in [BackupCodec.TABLES] and the settings in it).
     */
    @OptIn(FlowPreview::class)
    private fun startAutoBackup() = appScope.launch {
        settingsStore.settings
            .map { if (it.autoBackup) it.backupUri else null }
            .distinctUntilChanged()
            .collectLatest { uri ->
                if (uri == null) return@collectLatest
                val tableChanges = db.invalidationTracker
                    .createFlow(*BackupCodec.TABLES.toTypedArray(), emitInitialState = false)
                    .map { }
                val settingsChanges = settingsStore.settings
                    .map { Triple(it.currency, it.initialBalance, it.initialBalanceEpochDay) }
                    .distinctUntilChanged()
                    .drop(1) // the values at start are not a change
                    .map { }
                merge(tableChanges, settingsChanges)
                    .debounce(3_000)
                    .collect {
                        autoBackupError.value = runCatching { backup.backupTo(uri.toUri()) }
                            .exceptionOrNull()?.let { e -> e.message ?: e.javaClass.simpleName }
                    }
            }
    }
}

class BalanceApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

val Context.appContainer: AppContainer get() = (applicationContext as BalanceApp).container

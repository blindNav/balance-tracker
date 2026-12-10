package app.balancetracker

import androidx.core.net.toUri
import android.app.Application
import android.content.Context
import app.balancetracker.data.SeedCategories
import app.balancetracker.data.SettingsStore
import app.balancetracker.data.backup.BackupRepository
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

    /** While the app is running: rewrite the backup file 3 s after the last data change. */
    @OptIn(FlowPreview::class)
    private fun startAutoBackup() = appScope.launch {
        settingsStore.settings
            .map { if (it.autoBackup) it.backupUri else null }
            .distinctUntilChanged()
            .collectLatest { uri ->
                if (uri == null) return@collectLatest
                db.invalidationTracker.createFlow("transactions", "categories", emitInitialState = false)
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

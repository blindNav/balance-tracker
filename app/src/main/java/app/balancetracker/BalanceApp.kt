package app.balancetracker

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.core.net.toUri
import androidx.room.withTransaction
import app.balancetracker.data.AccountBalance
import app.balancetracker.data.AccountBalances
import app.balancetracker.data.AccountsRepository
import app.balancetracker.data.BankLoansRepository
import app.balancetracker.data.BalanceStart
import app.balancetracker.data.LoanSchedule
import app.balancetracker.data.LoanState
import app.balancetracker.data.LoanSummary
import app.balancetracker.data.PeopleRepository
import app.balancetracker.data.SeedCategories
import app.balancetracker.data.SettingsStore
import app.balancetracker.data.Today
import app.balancetracker.data.TransactionsRepository
import app.balancetracker.data.backup.AutoBackup
import app.balancetracker.data.backup.BackupCodec
import app.balancetracker.data.backup.BackupData
import app.balancetracker.data.backup.BackupRepository
import app.balancetracker.data.db.Account
import app.balancetracker.data.db.AppDatabase
import app.balancetracker.data.db.BankLoan
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.Person
import app.balancetracker.data.db.Txn
import app.balancetracker.data.export.ExportRepository
import app.balancetracker.data.recurring.RecurringPlanner
import app.balancetracker.data.startMillis
import app.balancetracker.data.stats.StatsRepository
import app.balancetracker.reminder.Reminder
import app.balancetracker.update.UpdateChecker
import app.balancetracker.update.UpdateResult
import app.balancetracker.update.UpdateSchedule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/** Manual dependency container — small app, no DI framework needed. */
@OptIn(ExperimentalCoroutinesApi::class)
class AppContainer(private val context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Today's date for every screen; see [onForeground]. */
    val today = Today()
    val db: AppDatabase = AppDatabase.build(context)
    val settingsStore = SettingsStore(context)
    val appVersion: String = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
    val backup = BackupRepository(context.applicationContext, db, settingsStore, appVersion)
    val stats = StatsRepository(db)
    val peopleRepo = PeopleRepository(db)
    val export = ExportRepository(context.applicationContext, db, settingsStore, stats)

    /**
     * All categories (archived too), one Room observer shared by every screen. Stopped 5 s after
     * the last screen stops collecting; the cached list is then dropped so nobody sees a stale one.
     */
    val categories: SharedFlow<List<Category>> = db.categoryDao().observeAll()
        .shareIn(appScope, SharingStarted.WhileSubscribed(5_000, replayExpirationMillis = 0), replay = 1)
    val categoriesById: Flow<Map<Long, Category>> = categories.map { list -> list.associateBy { it.id } }

    /** All people (archived too), shared like [categories]. */
    val people: SharedFlow<List<Person>> = db.personDao().observeAll()
        .shareIn(appScope, SharingStarted.WhileSubscribed(5_000, replayExpirationMillis = 0), replay = 1)
    val peopleById: Flow<Map<Long, Person>> = people.map { list -> list.associateBy { it.id } }

    val accountsRepo = AccountsRepository(db, settingsStore)

    /** All accounts (archived too), active ones first in their order; shared like [categories]. */
    val accounts: SharedFlow<List<Account>> = db.accountDao().observeAll()
        .shareIn(appScope, SharingStarted.WhileSubscribed(5_000, replayExpirationMillis = 0), replay = 1)
    val accountsById: Flow<Map<Long, Account>> = accounts.map { list -> list.associateBy { it.id } }

    /**
     * What the balance maths starts from: the start date and the starting balance of all accounts
     * (the main one's from the settings + the others'). Emits only when one of them changes.
     */
    val balanceStart: Flow<BalanceStart> =
        combine(settingsStore.balanceStart, db.accountDao().observeInitialSum()) { s, others ->
            s.copy(initialBalance = s.initialBalance?.plus(others))
        }.distinctUntilChanged()

    /** Every account (archived too) with its balance now; follows accounts, transactions and the settings. */
    val accountBalances: Flow<List<AccountBalance>> = settingsStore.balanceStart.flatMapLatest { s ->
        combine(accounts, db.txnDao().observeAccountNets(s.startMillis(ZoneId.systemDefault()))) { list, nets ->
            AccountBalances.of(list, s.initialBalance, nets)
        }
    }

    val transactions = TransactionsRepository(db, settingsStore.balanceStart)
    val bankLoansRepo = BankLoansRepository(db, transactions)
    private val zone = MutableStateFlow(ZoneId.systemDefault())

    /** All bank loans (closed ones too), open ones first; shared like [categories]. */
    val bankLoans: SharedFlow<List<BankLoan>> = db.bankLoanDao().observeAll()
        .shareIn(appScope, SharingStarted.WhileSubscribed(5_000, replayExpirationMillis = 0), replay = 1)
    val bankLoansById: Flow<Map<Long, BankLoan>> = bankLoans.map { list -> list.associateBy { it.id } }

    /** Every bank loan with its schedule and what was paid; follows loans, rates, their rows and today's date. */
    val bankLoanStates: SharedFlow<List<LoanState>> =
        combine(bankLoans, db.bankLoanDao().observeAllRates(), db.txnDao().observeBankLoanRows(), today.date) { loans, rates, rows, day ->
            val ratesByLoan = rates.groupBy { it.loanId }
            val rowsByLoan = rows.groupBy { it.bankLoanId }
            loans.map { LoanSchedule.of(it, ratesByLoan[it.id].orEmpty(), rowsByLoan[it.id].orEmpty(), day) }
        }.shareIn(appScope, SharingStarted.WhileSubscribed(5_000, replayExpirationMillis = 0), replay = 1)

    /** Every person's lent / debt balance and the totals; follows people and transactions. */
    val loans: Flow<LoanSummary> = combine(people, db.txnDao().observeLoanTotals(), LoanSummary::of)

    val updateChecker = UpdateChecker(appVersion)

    /** The transaction deleted last, until its "Undo" message has been shown; null = nothing to undo. */
    val lastDeleted = MutableStateFlow<Txn?>(null)

    /** Result of the last update check in this app session; null = not checked yet. */
    val updateResult = MutableStateFlow<UpdateResult?>(null)
    val updateChecking = MutableStateFlow(false)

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
        val added = mutableListOf<Txn>()
        db.withTransaction {
            for (r in db.recurringDao().getActive()) {
                val due = RecurringPlanner.due(r, today, zone)
                if (due.transactions.isEmpty()) continue
                added += due.transactions
                db.recurringDao().update(r.copy(lastAddedMonth = due.lastAddedMonth))
            }
            if (added.isNotEmpty()) transactions.insertAll(added)
        }
        added.size
    }

    fun applyRecurring() = appScope.launch(Dispatchers.IO) { applyRecurringNow() }

    /**
     * The app came (back) to the foreground. The process may have been alive since yesterday:
     * move "today" forward and add repeating transactions that became due meanwhile.
     * Also re-arm the reminder if the time zone changed: the armed alarm points at the old hour.
     */
    fun onForeground() {
        zone.value = ZoneId.systemDefault()
        today.refresh()
        applyRecurring()
        appScope.launch { Reminder.rescheduleIfZoneChanged(context, settingsStore.settings.first()) }
    }

    /** Held while [lastDeleted] and the rows change together: an "Undo" never lands in data restored meanwhile. */
    private val undoMutex = Mutex()

    /** Deletes [txn] and keeps it for [undoDelete]. */
    suspend fun deleteWithUndo(txn: Txn) = undoMutex.withLock {
        transactions.delete(txn)
        lastDeleted.value = txn
    }

    /** Puts a deleted transaction back, with its old id. Does nothing if it is no longer the last one deleted. */
    fun undoDelete(txn: Txn) = appScope.launch(Dispatchers.IO) {
        undoMutex.withLock {
            if (lastDeleted.compareAndSet(txn, null)) transactions.insertAll(listOf(txn))
        }
    }

    /** The "Undo" message for [txn] went away unused. */
    fun forgetDeleted(txn: Txn) {
        lastDeleted.compareAndSet(txn, null)
    }

    /**
     * Replaces all data with a backup file's, then adds the repeating transactions that became due
     * since it was made. A deletion from before the restore can no longer be undone.
     */
    suspend fun restoreBackup(data: BackupData) = withContext(NonCancellable + Dispatchers.IO) {
        undoMutex.withLock { backup.restore(data, onReplaced = { lastDeleted.value = null }) }
        try {
            applyRecurringNow()
        } catch (e: Exception) {
            // The data is restored; the next time the app opens tries again.
            Log.w("BalanceApp", "Adding repeating transactions after a restore failed", e)
        }
    }

    /** Manual check (Settings button). */
    fun checkForUpdates() = appScope.launch { runCheck() }

    /** Last automatic check attempt in this process (a failed check does not count as done). */
    @Volatile private var lastAutoAttemptMillis = 0L

    /** On app open; see [UpdateSchedule.autoCheckDue]. */
    fun autoCheckForUpdates() = appScope.launch {
        val s = settingsStore.settings.first()
        val now = System.currentTimeMillis()
        if (!UpdateSchedule.autoCheckDue(s.autoUpdateCheck, s.lastUpdateCheckMillis, lastAutoAttemptMillis, now)) return@launch
        lastAutoAttemptMillis = now
        runCheck()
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

    /** While the app is running: rewrite the backup file a few seconds after each change to what it stores. */
    private val autoBackup = AutoBackup(
        target = settingsStore.settings.map { if (it.autoBackup) it.backupUri else null },
        changes = {
            val tableChanges = db.invalidationTracker
                .createFlow(*BackupCodec.TABLES.toTypedArray(), emitInitialState = false)
                .map { }
            val settingsChanges = settingsStore.settings
                .map { Triple(it.currency, it.initialBalance, it.initialBalanceEpochDay) }
                .distinctUntilChanged()
                .drop(1) // the values at start are not a change
                .map { }
            merge(tableChanges, settingsChanges)
        },
        write = { uri -> backup.autoBackupTo(uri.toUri()) },
    )

    /** Last auto-backup failure, shown in Settings; null = OK. */
    val autoBackupError: StateFlow<String?> = autoBackup.error

    // Last in the class: the coroutines started here use properties declared above, which must be set first.
    init {
        appScope.launch(Dispatchers.IO) {
            val dao = db.categoryDao()
            if (dao.count() == 0) dao.insertAll(SeedCategories.all)
            accountsRepo.ensureMain()
            // At start and at every new day (also at midnight while the app stays open).
            today.date.collect { applyRecurringNow() }
        }
        // The first emission also fills older rows after a database upgrade.
        appScope.launch {
            combine(balanceStart, zone) { start, zone -> start.initialBalance to start.startMillis(zone) }
                .distinctUntilChanged()
                .collect { transactions.rebuild() }
        }
        appScope.launch { autoBackup.run() }
        keepReminderScheduled()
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

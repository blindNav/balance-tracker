package app.balancetracker.ui

import androidx.core.net.toUri
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.balancetracker.AppContainer
import app.balancetracker.appContainer
import android.net.Uri
import app.balancetracker.data.AppSettings
import app.balancetracker.data.backup.BackupData
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.Totals
import app.balancetracker.data.db.Txn
import app.balancetracker.data.stats.BalanceCalculator
import app.balancetracker.data.stats.DaySummary
import app.balancetracker.data.stats.MonthSummary
import app.balancetracker.data.stats.YearSummary
import app.balancetracker.update.UpdateResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

@Composable
inline fun <reified VM : ViewModel> appViewModel(crossinline create: (AppContainer) -> VM): VM {
    val container = LocalContext.current.appContainer
    return viewModel(factory = viewModelFactory { initializer { create(container) } })
}

internal val whileSubscribed = SharingStarted.WhileSubscribed(5_000)

class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    val settings: StateFlow<AppSettings?> =
        c.settingsStore.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setInitialBalance(amount: Long, epochDay: Long) =
        viewModelScope.launch { c.settingsStore.setInitialBalance(amount, epochDay) }

    fun finishOnboarding(onDone: () -> Unit) = viewModelScope.launch {
        c.settingsStore.setOnboardingDone()
        onDone()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(c: AppContainer) : ViewModel() {
    private val txnDao = c.db.txnDao()

    val recent: StateFlow<List<Txn>> = txnDao.observeRecent(200).stateIn(viewModelScope, whileSubscribed, emptyList())

    /** Initial balance + every non-excluded transaction since the initial-balance date. */
    val balance: StateFlow<Long?> = c.settingsStore.settings
        .filterNotNull()
        .flatMapLatest { s -> txnDao.observeNetSince(s.initialBalanceStartMillis).map { net -> s.initialBalance?.plus(net) } }
        .stateIn(viewModelScope, whileSubscribed, null)

    /** Income / spending of today. */
    val today: StateFlow<Totals> = run {
        val zone = ZoneId.systemDefault()
        val d = LocalDate.now()
        txnDao.observeTotals(
            d.atStartOfDay(zone).toInstant().toEpochMilli(),
            d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
        ).stateIn(viewModelScope, whileSubscribed, Totals(0, 0))
    }

    /** Income / spending of the current calendar month. */
    val thisMonth: StateFlow<Totals> = run {
        val zone = ZoneId.systemDefault()
        val first = LocalDate.now().withDayOfMonth(1)
        val from = first.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = first.plusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli()
        txnDao.observeTotals(from, to).stateIn(viewModelScope, whileSubscribed, Totals(0, 0))
    }

    val categories: StateFlow<Map<Long, Category>> = c.db.categoryDao().observeAll()
        .map { list -> list.associateBy { it.id } }
        .stateIn(viewModelScope, whileSubscribed, emptyMap())

    /** Categories with a monthly budget and what was spent on them this month. */
    val budgets: StateFlow<List<BudgetStatus>> = run {
        val zone = ZoneId.systemDefault()
        val first = LocalDate.now().withDayOfMonth(1)
        val spent = txnDao.observeSpendingByCategory(
            first.atStartOfDay(zone).toInstant().toEpochMilli(),
            first.plusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli(),
        )
        combine(c.db.categoryDao().observeAll(), spent) { cats, totals ->
            val byId = totals.associate { it.categoryId to it.total }
            cats.filter { !it.archived && it.monthlyBudget != null }
                .map { BudgetStatus(it, byId[it.id] ?: 0) }
                .sortedByDescending { it.ratio }
        }.stateIn(viewModelScope, whileSubscribed, emptyList())
    }
}

/** Spending against a category's monthly budget. */
data class BudgetStatus(val category: Category, val spent: Long) {
    val budget: Long get() = category.monthlyBudget ?: 0
    val ratio: Float get() = if (budget > 0) spent.toFloat() / budget else 0f
    val over: Boolean get() = spent > budget
}

/** Add (id == null) or edit one transaction. */
class TxnEditViewModel(private val c: AppContainer, private val id: Long?) : ViewModel() {
    private val dao = c.db.txnDao()

    val categories: StateFlow<List<Category>> = c.db.categoryDao().observeAll()
        .map { list -> list.filterNot { it.archived } }
        .stateIn(viewModelScope, whileSubscribed, emptyList())

    /** null while loading an existing transaction; for a new one it is ready at once. */
    private val _loaded = MutableStateFlow(id == null)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    var original: Txn? = null
        private set

    init {
        if (id != null) viewModelScope.launch {
            original = dao.byId(id)
            _loaded.value = true
        }
    }

    fun save(txn: Txn, onDone: () -> Unit) = viewModelScope.launch {
        if (txn.id == 0L) dao.insert(txn) else dao.update(txn)
        onDone()
    }

    fun delete(onDone: () -> Unit) = viewModelScope.launch {
        original?.let { dao.delete(it) }
        onDone()
    }
}

/** Month and Year sheets, computed with [BalanceCalculator] like the Excel file. */
@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModel(c: AppContainer) : ViewModel() {
    private val txnDao = c.db.txnDao()

    /** null until settings load or when no initial balance is set. */
    private val calcAndRows: Flow<Pair<BalanceCalculator, List<Txn>>?> = c.settingsStore.settings
        .flatMapLatest { s ->
            val initial = s.initialBalance
            val calc = initial?.let { BalanceCalculator(it, LocalDate.ofEpochDay(s.initialBalanceEpochDay), ZoneId.systemDefault()) }
            txnDao.observeCountedSince(s.initialBalanceStartMillis).map { rows -> calc?.let { it to rows } }
        }

    val startEpochDay: StateFlow<Long?> = c.settingsStore.settings
        .map { it.initialBalanceEpochDay }
        .stateIn(viewModelScope, whileSubscribed, null)

    private val _month = MutableStateFlow(YearMonth.now())
    val selectedMonth: StateFlow<YearMonth> = _month.asStateFlow()

    private val _year = MutableStateFlow(LocalDate.now().year)
    val selectedYear: StateFlow<Int> = _year.asStateFlow()

    fun setMonth(m: YearMonth) { _month.value = m }
    fun setYear(y: Int) { _year.value = y }

    /** Loaded = false until the first calculation is ready. */
    data class MonthState(val loaded: Boolean, val summary: MonthSummary?)
    data class YearState(val loaded: Boolean, val summary: YearSummary?)

    val month: StateFlow<MonthState> = combine(calcAndRows, _month) { cr, m ->
        MonthState(true, cr?.let { (calc, rows) -> calc.month(m, rows) })
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, whileSubscribed, MonthState(false, null))

    val year: StateFlow<YearState> = combine(calcAndRows, _year) { cr, y ->
        YearState(true, cr?.let { (calc, rows) -> calc.year(y, rows) })
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, whileSubscribed, YearState(false, null))

    val categories: StateFlow<Map<Long, Category>> = c.db.categoryDao().observeAll()
        .map { list -> list.associateBy { it.id } }
        .stateIn(viewModelScope, whileSubscribed, emptyMap())
}

/** One day: what was spent / received, balance before and after. */
@OptIn(ExperimentalCoroutinesApi::class)
class DayViewModel(c: AppContainer, initialEpochDay: Long) : ViewModel() {
    private val txnDao = c.db.txnDao()
    private val _date = MutableStateFlow(LocalDate.ofEpochDay(initialEpochDay))
    val date: StateFlow<LocalDate> = _date.asStateFlow()

    fun setDate(d: LocalDate) { _date.value = d }

    data class DayState(
        val loaded: Boolean,
        /** null before the starting date or without an initial balance. */
        val summary: DaySummary?,
        /** Every transaction of the day, including own transfers (not counted). */
        val all: List<Txn>,
        val startEpochDay: Long?,
    )

    val state: StateFlow<DayState> = combine(c.settingsStore.settings, _date) { s, d -> s to d }
        .flatMapLatest { (s, d) ->
            val zone = ZoneId.systemDefault()
            val from = d.atStartOfDay(zone).toInstant().toEpochMilli()
            val to = d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            combine(txnDao.observeCountedSince(s.initialBalanceStartMillis), txnDao.observeBetween(from, to)) { counted, dayRows ->
                val calc = s.initialBalance?.let { BalanceCalculator(it, LocalDate.ofEpochDay(s.initialBalanceEpochDay), zone) }
                DayState(true, calc?.day(d, counted), dayRows, s.initialBalanceEpochDay)
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, whileSubscribed, DayState(false, null, emptyList(), null))

    val categories: StateFlow<Map<Long, Category>> = c.db.categoryDao().observeAll()
        .map { list -> list.associateBy { it.id } }
        .stateIn(viewModelScope, whileSubscribed, emptyMap())
}

/** Backup to / restore from a file picked with the system picker (e.g. Google Drive). */
class BackupViewModel(private val c: AppContainer) : ViewModel() {
    val settings: StateFlow<AppSettings?> = c.settingsStore.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val autoBackupError: StateFlow<String?> = c.autoBackupError.asStateFlow()

    data class PendingRestore(val data: BackupData)

    private val _pending = MutableStateFlow<PendingRestore?>(null)
    val pending: StateFlow<PendingRestore?> = _pending.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** User created / picked the backup file (e.g. in Google Drive): remember it and write it now. */
    fun chooseTarget(uri: Uri) = viewModelScope.launch {
        c.backup.rememberAccess(uri)
        c.settingsStore.setBackupUri(uri.toString())
        backup(uri)
    }

    fun backupNow() {
        settings.value?.backupUri?.let { viewModelScope.launch { backup(it.toUri()) } }
    }

    private suspend fun backup(uri: Uri) {
        _busy.value = true
        _message.value = runCatching { c.backup.backupTo(uri) }.fold(
            onSuccess = { "Backed up ${it.transactions.size} transactions." },
            onFailure = { "Backup failed (${it.message ?: it.javaClass.simpleName}). Choose the backup file again." },
        )
        _busy.value = false
    }

    fun setAutoBackup(enabled: Boolean) = viewModelScope.launch { c.settingsStore.setAutoBackup(enabled) }

    fun prepareRestore(uri: Uri) = viewModelScope.launch {
        runCatching { c.backup.read(uri) }
            .onSuccess { _pending.value = PendingRestore(it) }
            .onFailure { _message.value = "Cannot restore: ${it.message ?: it.javaClass.simpleName}" }
    }

    fun cancelRestore() { _pending.value = null }

    fun confirmRestore(onDone: () -> Unit) = viewModelScope.launch {
        val p = _pending.value ?: return@launch
        _pending.value = null
        _busy.value = true
        runCatching { c.backup.restore(p.data) }
            .onSuccess {
                _message.value = "Restored ${p.data.transactions.size} transactions."
                onDone()
            }
            .onFailure { _message.value = "Restore failed: ${it.message ?: it.javaClass.simpleName}" }
        _busy.value = false
    }
}

/** App version + update check against GitHub Releases. */
class UpdateViewModel(private val c: AppContainer) : ViewModel() {
    val installedVersion: String = c.appVersion
    val result: StateFlow<UpdateResult?> = c.updateResult.asStateFlow()
    val checking: StateFlow<Boolean> = c.updateChecking.asStateFlow()
    val autoCheck: StateFlow<Boolean> = c.settingsStore.settings.map { it.autoUpdateCheck }
        .stateIn(viewModelScope, whileSubscribed, true)

    fun checkNow() { c.checkForUpdates() }
    fun setAutoCheck(enabled: Boolean) = viewModelScope.launch { c.settingsStore.setAutoUpdateCheck(enabled) }
}


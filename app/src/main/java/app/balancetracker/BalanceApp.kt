package app.balancetracker

import android.app.Application
import android.content.Context
import android.net.Uri
import app.balancetracker.data.SeedCategories
import app.balancetracker.data.SettingsStore
import app.balancetracker.data.backup.BackupRepository
import app.balancetracker.data.db.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Manual dependency container — small app, no DI framework needed. */
class AppContainer(context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db: AppDatabase = AppDatabase.build(context)
    val settingsStore = SettingsStore(context)
    val appVersion: String = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
    val backup = BackupRepository(context.applicationContext, db, settingsStore, appVersion)

    /** Last auto-backup failure, shown in Settings; null = OK. */
    val autoBackupError = MutableStateFlow<String?>(null)

    init {
        appScope.launch(Dispatchers.IO) {
            val dao = db.categoryDao()
            if (dao.count() == 0) dao.insertAll(SeedCategories.all)
        }
        startAutoBackup()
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
                        autoBackupError.value = runCatching { backup.backupTo(Uri.parse(uri)) }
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

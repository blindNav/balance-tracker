package app.balancetracker.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.LocalDate

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

data class AppSettings(
    val currency: String = "VND",
    /** Starting balance of the main account (other accounts keep theirs in the accounts table); null = not set up yet. */
    val initialBalance: Long? = null,
    /** Epoch day; transactions before this day are not counted. */
    val initialBalanceEpochDay: Long = LocalDate.now().toEpochDay(),
    val onboardingDone: Boolean = false,
    /** content:// URI of the backup file the user picked (e.g. in Google Drive); null = not set. */
    val backupUri: String? = null,
    val lastBackupMillis: Long? = null,
    /** Write the backup file again a few seconds after each change. */
    val autoBackup: Boolean = false,
    /**
     * Set by a restore: [backupUri] still holds the backup from before it, so auto backup leaves the
     * file alone until the user backs up to it or picks another one.
     */
    val backupPaused: Boolean = false,
    /** Ask GitHub for a newer release at most once a day when the app opens. */
    val autoUpdateCheck: Boolean = true,
    val lastUpdateCheckMillis: Long = 0,
    /** Daily "enter your spending" notification. */
    val reminderEnabled: Boolean = false,
    /** Time of day, minutes after midnight (default 21:00). */
    val reminderMinutes: Int = 21 * 60,
    /** Skip the reminder on days that already have a transaction. */
    val reminderOnlyIfEmpty: Boolean = true,
    /**
     * Copy of the in-app language ("" = phone language, "en", "vi") for text made outside a screen
     * (reminder, exports) on Android 12 and older; see ui/Language.kt.
     */
    val language: String = "",
)

class SettingsStore(private val dataStore: DataStore<Preferences>) {
    constructor(context: Context) : this(context.dataStore)

    private object Keys {
        val currency = stringPreferencesKey("currency")
        val initialBalance = longPreferencesKey("initial_balance")
        val initialBalanceDay = longPreferencesKey("initial_balance_epoch_day")
        val onboardingDone = booleanPreferencesKey("onboarding_done")
        val backupUri = stringPreferencesKey("backup_uri")
        val lastBackup = longPreferencesKey("last_backup_millis")
        val autoBackup = booleanPreferencesKey("auto_backup")
        val backupPaused = booleanPreferencesKey("backup_paused")
        val autoUpdateCheck = booleanPreferencesKey("auto_update_check")
        val lastUpdateCheck = longPreferencesKey("last_update_check_millis")
        val reminderEnabled = booleanPreferencesKey("reminder_enabled")
        val reminderMinutes = intPreferencesKey("reminder_minutes")
        val reminderOnlyIfEmpty = booleanPreferencesKey("reminder_only_if_empty")
        val language = stringPreferencesKey("language")
    }

    val settings: Flow<AppSettings> = dataStore.data.map { p ->
        val d = AppSettings()
        AppSettings(
            currency = p[Keys.currency] ?: d.currency,
            initialBalance = p[Keys.initialBalance],
            initialBalanceEpochDay = p[Keys.initialBalanceDay] ?: d.initialBalanceEpochDay,
            onboardingDone = p[Keys.onboardingDone] ?: false,
            backupUri = p[Keys.backupUri],
            lastBackupMillis = p[Keys.lastBackup],
            autoBackup = p[Keys.autoBackup] ?: false,
            backupPaused = p[Keys.backupPaused] ?: false,
            autoUpdateCheck = p[Keys.autoUpdateCheck] ?: true,
            lastUpdateCheckMillis = p[Keys.lastUpdateCheck] ?: 0,
            reminderEnabled = p[Keys.reminderEnabled] ?: false,
            reminderMinutes = p[Keys.reminderMinutes] ?: d.reminderMinutes,
            reminderOnlyIfEmpty = p[Keys.reminderOnlyIfEmpty] ?: true,
            language = p[Keys.language] ?: "",
        )
    }.distinctUntilChanged()

    /**
     * The main account's initial balance and the start date; emits only when one of them changes.
     * The balance maths uses AppContainer.balanceStart, which adds the other accounts.
     */
    val balanceStart: Flow<BalanceStart> = settings.balanceStart()

    suspend fun setInitialBalance(amount: Long, epochDay: Long) = dataStore.edit {
        it[Keys.initialBalance] = amount
        it[Keys.initialBalanceDay] = epochDay
    }

    suspend fun setOnboardingDone() = dataStore.edit { it[Keys.onboardingDone] = true }

    /** A newly picked file: auto backup may write to it. */
    suspend fun setBackupUri(uri: String) = dataStore.edit {
        it[Keys.backupUri] = uri
        it[Keys.backupPaused] = false
    }

    /** The backup file now holds the current data, so a pause ends. */
    suspend fun setLastBackup(millis: Long) = dataStore.edit {
        it[Keys.lastBackup] = millis
        it[Keys.backupPaused] = false
    }

    /** See [AppSettings.backupPaused]. Without a backup file there is nothing to protect. */
    suspend fun setBackupPaused(paused: Boolean) = dataStore.edit { it[Keys.backupPaused] = paused && it[Keys.backupUri] != null }

    suspend fun setAutoBackup(enabled: Boolean) = dataStore.edit { it[Keys.autoBackup] = enabled }

    suspend fun setAutoUpdateCheck(enabled: Boolean) = dataStore.edit { it[Keys.autoUpdateCheck] = enabled }

    suspend fun setLastUpdateCheck(millis: Long) = dataStore.edit { it[Keys.lastUpdateCheck] = millis }

    suspend fun setReminder(enabled: Boolean, minutes: Int, onlyIfEmpty: Boolean) = dataStore.edit {
        it[Keys.reminderEnabled] = enabled
        it[Keys.reminderMinutes] = minutes
        it[Keys.reminderOnlyIfEmpty] = onlyIfEmpty
    }

    suspend fun setLanguage(tag: String) = dataStore.edit { it[Keys.language] = tag }

    /** Back to a fresh install (device tests). */
    suspend fun clearAll() = dataStore.edit { it.clear() }

    /** Restore: settings from a backup file. */
    suspend fun restore(currency: String, initialBalance: Long?, epochDay: Long) = dataStore.edit {
        it[Keys.currency] = currency
        if (initialBalance != null) it[Keys.initialBalance] = initialBalance else it.remove(Keys.initialBalance)
        it[Keys.initialBalanceDay] = epochDay
        it[Keys.onboardingDone] = true
    }
}

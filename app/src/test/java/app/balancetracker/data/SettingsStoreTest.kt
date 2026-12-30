package app.balancetracker.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsStoreTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store by lazy {
        SettingsStore(PreferenceDataStoreFactory.create(scope = scope) { folder.root.resolve("settings.preferences_pb") })
    }

    @After
    fun tearDown() = scope.cancel()

    private fun settings() = runBlocking { store.settings.first() }

    @Test
    fun fresh_install_defaults() {
        val s = settings()
        assertEquals("VND", s.currency)
        assertNull(s.initialBalance)
        assertFalse(s.onboardingDone)
        assertFalse(s.autoBackup)
        assertTrue(s.autoUpdateCheck)
        assertFalse(s.reminderEnabled)
        assertEquals(21 * 60, s.reminderMinutes)
        assertTrue(s.reminderOnlyIfEmpty)
    }

    @Test
    fun values_are_stored() = runBlocking {
        store.setInitialBalance(1_500_000, 20_000)
        store.setOnboardingDone()
        store.setAutoBackup(true)
        store.setReminder(enabled = true, minutes = 8 * 60 + 30, onlyIfEmpty = false)
        val s = settings()
        assertEquals(1_500_000L, s.initialBalance)
        assertEquals(20_000L, s.initialBalanceEpochDay)
        assertTrue(s.onboardingDone)
        assertTrue(s.autoBackup)
        assertTrue(s.reminderEnabled)
        assertEquals(8 * 60 + 30, s.reminderMinutes)
        assertFalse(s.reminderOnlyIfEmpty)
    }

    /** The pause after a restore survives a restart and ends when the user backs up or picks a file. */
    @Test
    fun backup_pause_ends_with_a_backup_or_a_new_file() = runBlocking {
        store.setBackupPaused(true)
        assertFalse("no file to protect", settings().backupPaused)
        store.setBackupUri("content://a")
        store.setAutoBackup(true)
        store.setBackupPaused(true)
        store.restore("VND", 1_000, 19_000)
        assertTrue(settings().backupPaused)
        assertEquals("content://a", settings().backupUri)
        assertTrue(settings().autoBackup)
        store.setLastBackup(5)
        assertFalse(settings().backupPaused)
        store.setBackupPaused(true)
        store.setBackupUri("content://b")
        assertFalse(settings().backupPaused)
    }

    @Test
    fun backup_pause_survives_a_restart() = runBlocking {
        val file = folder.root.resolve("restart.preferences_pb")
        val first = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        SettingsStore(PreferenceDataStoreFactory.create(scope = first) { file }).run {
            setBackupUri("content://a")
            setBackupPaused(true)
        }
        first.coroutineContext.job.cancelAndJoin()
        assertTrue(SettingsStore(PreferenceDataStoreFactory.create(scope = scope) { file }).settings.first().backupPaused)
    }

    /** A backup without an initial balance removes the current one, and the app skips onboarding. */
    @Test
    fun restore_replaces_balance_settings() = runBlocking {
        store.setInitialBalance(1_500_000, 20_000)
        store.setReminder(enabled = true, minutes = 600, onlyIfEmpty = true)
        store.restore("VND", initialBalance = null, epochDay = 19_000)
        val s = settings()
        assertNull(s.initialBalance)
        assertEquals(19_000L, s.initialBalanceEpochDay)
        assertTrue(s.onboardingDone)
        assertTrue("restore keeps settings that are not in the file", s.reminderEnabled)
    }
}

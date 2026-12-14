package app.balancetracker.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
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

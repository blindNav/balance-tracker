package app.balancetracker

import android.Manifest
import android.app.NotificationManager
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.balancetracker.reminder.Reminder
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The daily reminder posts its notification (what the alarm does at the chosen time). Emulator only. */
@RunWith(AndroidJUnit4::class)
class ReminderDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val c = context.appContainer
    private val nm = context.getSystemService(NotificationManager::class.java)

    @Before
    fun setUp() {
        assumeTrue("Changes app data: emulator only", Build.FINGERPRINT.contains("generic") || Build.HARDWARE.contains("ranchu"))
        if (Build.VERSION.SDK_INT >= 33) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        nm.cancelAll()
        runBlocking { c.db.txnDao().deleteAll() }
    }

    @After
    fun tearDown() = runBlocking {
        c.settingsStore.setReminder(false, 21 * 60, true)
        nm.cancelAll()
    }

    private fun texts() = nm.activeNotifications.map { it.notification.extras.getCharSequence("android.text").toString() }

    /** notify() is handled asynchronously by the system: wait up to 3 s for it to show. */
    private fun postedTexts(): List<String> {
        repeat(30) { texts().let { if (it.isNotEmpty()) return it }; Thread.sleep(100) }
        return texts()
    }

    @Test
    fun posts_when_nothing_entered_today() = runBlocking {
        c.settingsStore.setReminder(true, 21 * 60, true)
        Reminder.fire(context)
        assertEquals(listOf("Nothing entered today yet. Tap to add your spending."), postedTexts())
    }

    @Test
    fun stays_quiet_when_off() = runBlocking {
        c.settingsStore.setReminder(false, 21 * 60, false)
        Reminder.fire(context)
        Thread.sleep(500)
        assertTrue(texts().isEmpty())
    }
}

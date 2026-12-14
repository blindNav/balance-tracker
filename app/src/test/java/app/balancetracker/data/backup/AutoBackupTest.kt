package app.balancetracker.data.backup

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class AutoBackupTest {

    private val target = MutableStateFlow<String?>("content://backup")
    private val changes = MutableSharedFlow<Unit>()
    private val written = mutableListOf<String>()
    private var failWith: Exception? = null
    private var gate: CompletableDeferred<Unit>? = null

    private val autoBackup = AutoBackup(
        target = target,
        changes = { changes },
        write = { uri ->
            gate?.await()
            failWith?.let { throw it }
            written += uri
        },
    )

    private fun TestScope.start() = backgroundScope.launch { autoBackup.run() }.also { runCurrent() }

    private fun TestScope.change() {
        launch { changes.emit(Unit) }
        runCurrent()
    }

    @Test
    fun writes_once_a_few_seconds_after_the_last_change() = runTest {
        start()
        change()
        advanceTimeBy(1_000)
        change()
        advanceTimeBy(AutoBackup.DEBOUNCE_MS - 1)
        assertEquals(emptyList<String>(), written)
        advanceTimeBy(2)
        assertEquals(listOf("content://backup"), written)
    }

    @Test
    fun failure_is_shown_until_the_next_good_backup() = runTest {
        start()
        failWith = IOException("Drive is offline")
        change()
        advanceTimeBy(AutoBackup.DEBOUNCE_MS + 1)
        assertEquals("Drive is offline", autoBackup.error.value)

        failWith = null
        change()
        advanceTimeBy(AutoBackup.DEBOUNCE_MS + 1)
        assertNull(autoBackup.error.value)
    }

    @Test
    fun turning_auto_backup_off_clears_the_error() = runTest {
        start()
        failWith = IOException("denied")
        change()
        advanceTimeBy(AutoBackup.DEBOUNCE_MS + 1)
        assertEquals("denied", autoBackup.error.value)

        target.value = null
        runCurrent()
        assertNull(autoBackup.error.value)
    }

    /** Switching the file or the switch while a backup is being written cancels it: not a failure. */
    @Test
    fun cancelled_backup_is_not_an_error() = runTest {
        start()
        gate = CompletableDeferred() // the write hangs until the target changes
        change()
        advanceTimeBy(AutoBackup.DEBOUNCE_MS + 1)
        target.value = "content://other"
        runCurrent()
        assertNull(autoBackup.error.value)
        assertEquals(emptyList<String>(), written)
    }
}

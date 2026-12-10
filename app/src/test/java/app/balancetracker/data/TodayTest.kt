package app.balancetracker.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** [Today] with a fake clock: the date moves on at midnight and when the app comes back to the foreground. */
@OptIn(ExperimentalCoroutinesApi::class)
class TodayTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val dec31 = LocalDate.of(2026, 12, 31)

    /** Collects [Today.date] until the test ends. */
    private fun TestScope.collect(today: Today): List<LocalDate> {
        val seen = mutableListOf<LocalDate>()
        backgroundScope.launch { today.date.collect { seen += it } }
        runCurrent()
        return seen
    }

    @Test
    fun new_date_right_after_midnight_not_before() = runTest {
        val start = ZonedDateTime.of(2026, 12, 31, 23, 59, 0, 0, zone)
        // the fake clock runs with the test's virtual time
        val seen = collect(Today { start.plus(Duration.ofMillis(currentTime)) })
        assertEquals(listOf(dec31), seen)

        advanceTimeBy(59_000) // 23:59:59
        runCurrent()
        assertEquals(listOf(dec31), seen)

        advanceTimeBy(2_000) // 00:00:01
        runCurrent()
        assertEquals(listOf(dec31, dec31.plusDays(1)), seen)

        advanceTimeBy(Duration.ofHours(24).toMillis())
        runCurrent()
        assertEquals(listOf(dec31, dec31.plusDays(1), dec31.plusDays(2)), seen)
    }

    @Test
    fun refresh_reads_the_clock_again_after_the_phone_slept() = runTest {
        // a clock the test sets by hand: time passes on the wall, none in the app (as during sleep)
        var now = ZonedDateTime.of(2026, 12, 31, 22, 0, 0, 0, zone)
        val today = Today { now }
        val seen = collect(today)
        assertEquals(listOf(dec31), seen)

        now = now.plusHours(9) // 07:00 the next morning
        runCurrent()
        assertEquals("nothing tells the flow that time passed", listOf(dec31), seen)

        today.refresh()
        runCurrent()
        assertEquals(listOf(dec31, dec31.plusDays(1)), seen)
    }

    @Test
    fun refresh_on_the_same_day_emits_nothing_new() = runTest {
        val now = ZonedDateTime.of(2026, 12, 31, 9, 0, 0, 0, zone)
        val today = Today { now }
        val seen = collect(today)
        today.refresh()
        today.refresh()
        runCurrent()
        assertEquals(listOf(dec31), seen)
    }

    @Test
    fun start_millis_is_local_midnight() {
        assertEquals(
            ZonedDateTime.of(2026, 12, 31, 0, 0, 0, 0, zone).toInstant().toEpochMilli(),
            dec31.startMillis(zone),
        )
    }
}

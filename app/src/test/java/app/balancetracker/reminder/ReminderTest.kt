package app.balancetracker.reminder

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ReminderTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private fun at(s: String) = ZonedDateTime.of(java.time.LocalDateTime.parse(s), zone)

    @Test
    fun later_today_or_tomorrow() {
        assertEquals(at("2026-12-10T21:00"), Reminder.nextTrigger(at("2026-12-10T10:00"), 21 * 60))
        assertEquals(at("2026-12-11T21:00"), Reminder.nextTrigger(at("2026-12-10T21:00"), 21 * 60))
        assertEquals(at("2026-12-11T08:30"), Reminder.nextTrigger(at("2026-12-10T22:15"), 8 * 60 + 30))
        assertEquals(at("2027-01-01T00:00"), Reminder.nextTrigger(at("2026-12-31T23:59"), 0))
    }
}

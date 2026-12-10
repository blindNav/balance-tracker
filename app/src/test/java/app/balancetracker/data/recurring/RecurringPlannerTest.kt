package app.balancetracker.data.recurring

import app.balancetracker.data.db.Recurring
import app.balancetracker.data.db.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

class RecurringPlannerTest {
    private val zone = ZoneOffset.UTC

    private fun rec(day: Int, start: String, last: String? = null, active: Boolean = true) = Recurring(
        id = 1, amount = 10_000_000, type = TxType.INCOME, categoryId = 1, note = "Salary",
        dayOfMonth = day,
        startMonth = YearMonth.parse(start).monthIndex(),
        lastAddedMonth = last?.let { YearMonth.parse(it).monthIndex() },
        active = active,
    )

    private fun dates(r: Recurring, today: String) =
        RecurringPlanner.due(r, LocalDate.parse(today), zone).transactions
            .map { Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate().toString() }

    @Test
    fun month_index_round_trip() {
        val m = YearMonth.of(2026, 12)
        assertEquals(m, monthOf(m.monthIndex()))
        assertEquals(YearMonth.of(2027, 1), monthOf(m.monthIndex() + 1))
    }

    @Test
    fun adds_every_missed_month_up_to_today() {
        assertEquals(listOf("2026-10-05", "2026-11-05", "2026-12-05"), dates(rec(5, "2026-10"), "2026-12-10"))
    }

    @Test
    fun not_before_the_day_of_month() {
        assertEquals(listOf("2026-11-25"), dates(rec(25, "2026-11"), "2026-12-10"))
        assertEquals(listOf("2026-11-25", "2026-12-25"), dates(rec(25, "2026-11"), "2026-12-25"))
    }

    @Test
    fun continues_after_last_added_and_never_repeats() {
        val r = rec(5, "2026-01", last = "2026-11")
        assertEquals(listOf("2026-12-05"), dates(r, "2026-12-10"))
        val res = RecurringPlanner.due(r, LocalDate.parse("2026-12-10"), zone)
        assertEquals(YearMonth.of(2026, 12).monthIndex(), res.lastAddedMonth)
        assertTrue(dates(r.copy(lastAddedMonth = res.lastAddedMonth), "2026-12-31").isEmpty())
    }

    @Test
    fun day_31_uses_last_day_of_short_months() {
        assertEquals(listOf("2027-01-31", "2027-02-28", "2027-03-31", "2027-04-30"), dates(rec(31, "2027-01"), "2027-04-30"))
    }

    @Test
    fun paused_adds_nothing_and_keeps_note_and_amount() {
        assertTrue(dates(rec(1, "2026-01", active = false), "2026-12-10").isEmpty())
        val t = RecurringPlanner.due(rec(1, "2026-12"), LocalDate.parse("2026-12-10"), zone).transactions.single()
        assertEquals(10_000_000, t.amount)
        assertEquals("Salary", t.note)
        assertEquals(1L, t.categoryId)
    }

    @Test
    fun next_date() {
        assertEquals(LocalDate.parse("2026-12-25"), RecurringPlanner.nextDate(rec(25, "2026-12"), LocalDate.parse("2026-12-10")))
        assertEquals(LocalDate.parse("2027-01-05"), RecurringPlanner.nextDate(rec(5, "2026-01", last = "2026-12"), LocalDate.parse("2026-12-10")))
        assertNull(RecurringPlanner.nextDate(rec(5, "2026-01", active = false), LocalDate.parse("2026-12-10")))
    }
}

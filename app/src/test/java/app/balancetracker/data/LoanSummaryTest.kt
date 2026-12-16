package app.balancetracker.data

import app.balancetracker.data.db.LoanTotals
import app.balancetracker.data.db.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LoanSummaryTest {
    private val chi = Person(1, "Chi", initialLent = 100_000)
    private val binh = Person(2, "Bình", initialDebt = 50_000, archived = true)
    private val dung = Person(3, "Dũng")

    @Test
    fun initial_amounts_plus_entries_per_person_and_in_total() {
        val s = LoanSummary.of(
            listOf(chi, binh, dung),
            listOf(LoanTotals(1, lent = 500_000, lentRepaid = 200_000, borrowed = 0, debtRepaid = 0), LoanTotals(2, 0, 0, 1_000_000, 400_000)),
        )
        assertEquals(listOf(chi, binh, dung), s.people.map { it.person })
        assertEquals(400_000L, s.of(1)!!.owesYou)
        assertEquals(650_000L, s.of(2)!!.youOwe) // archived people still count
        assertEquals(0L, s.of(3)!!.owesYou)
        assertEquals(400_000L, s.totalLent)
        assertEquals(650_000L, s.totalDebt)
    }

    @Test
    fun entries_of_unknown_people_are_kept_as_one_row() {
        val s = LoanSummary.of(listOf(chi), listOf(LoanTotals(null, 10, 0, 0, 0), LoanTotals(99, 5, 0, 7, 0)))
        assertEquals(2, s.people.size)
        assertNull(s.people.last().person)
        assertEquals(15L, s.people.last().owesYou)
        assertEquals(100_000L + 15, s.totalLent)
        assertEquals(7L, s.totalDebt)
    }

    @Test
    fun overpaid_shows_as_negative() {
        val s = LoanSummary.of(listOf(dung), listOf(LoanTotals(3, lent = 100, lentRepaid = 150, borrowed = 0, debtRepaid = 0)))
        assertEquals(-50L, s.totalLent)
    }
}

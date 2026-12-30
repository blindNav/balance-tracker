package app.balancetracker.ui.history

import app.balancetracker.data.db.TxType
import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryFilterTest {
    private val filter = HistoryFilter(text = "pho", type = TxType.EXPENSE, categoryId = 3, accountId = 2, period = Period.THIS_YEAR)

    @Test
    fun existing_choices_stay() {
        assertEquals(filter, filter.onlyExisting(setOf(1, 2), setOf(3, 4)))
    }

    @Test
    fun a_deleted_account_or_category_is_cleared_and_the_rest_stays() {
        assertEquals(filter.copy(accountId = null), filter.onlyExisting(setOf(1, 5), setOf(3)))
        assertEquals(filter.copy(categoryId = null), filter.onlyExisting(setOf(1, 2), setOf(4)))
    }

    /** The account chips are hidden with one account: its filter could not be turned off. */
    @Test
    fun the_only_account_is_no_filter() {
        assertEquals(null, filter.copy(accountId = 1).onlyExisting(setOf(1), setOf(3)).accountId)
    }
}

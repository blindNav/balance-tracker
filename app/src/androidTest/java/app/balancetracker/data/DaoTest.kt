package app.balancetracker.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.balancetracker.data.db.AppDatabase
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.Recurring
import app.balancetracker.data.db.SearchTotals
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import app.balancetracker.data.db.escapeLike
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Real SQLite queries (search, budgets, category usage) on an in-memory database. */
@RunWith(AndroidJUnit4::class)
class DaoTest {
    private lateinit var db: AppDatabase

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, AppDatabase::class.java).build()
        db.categoryDao().insertAll(
            listOf(
                Category(1, "Monthly income", TxType.INCOME, 0, 0),
                Category(3, "Food", TxType.EXPENSE, 0, 0, monthlyBudget = 40_000),
                Category(4, "Transportation", TxType.EXPENSE, 0, 1),
            ),
        )
        db.txnDao().insertAll(
            listOf(
                Txn(1, 10_000_000, TxType.INCOME, 1_000, 1, note = "Salary"),
                Txn(2, 45_000, TxType.EXPENSE, 2_000, 3, note = "phở bò"),
                Txn(3, 30_000, TxType.EXPENSE, 3_000, 4),
                Txn(4, 145_000, TxType.EXPENSE, 4_000, 3, excluded = true),
            ),
        )
    }

    @After
    fun tearDown() = db.close()

    private fun search(text: String = "", digits: String = "", type: TxType? = null, cat: Long? = null) = runBlocking {
        db.txnDao().search(escapeLike(text), digits, type, cat, Long.MIN_VALUE, Long.MAX_VALUE, 100).first().map { it.id }
    }

    private fun totals(text: String = "", type: TxType? = null) = runBlocking {
        db.txnDao().searchTotals(escapeLike(text), "", type, null, Long.MIN_VALUE, Long.MAX_VALUE).first()
    }

    @Test
    fun search_by_amount_digits_only_matches_amounts() {
        assertEquals(listOf(4L, 2L), search(digits = "45000"))
        assertEquals(listOf(1L), search(digits = "10000000"))
        assertEquals(emptyList<Long>(), search(digits = "99"))
    }

    @Test
    fun search_by_note_category_type_and_category() {
        assertEquals(listOf(2L), search("phở"))
        assertEquals(listOf(4L, 2L), search("food"))
        assertEquals(listOf(4L, 3L, 2L), search(type = TxType.EXPENSE))
        assertEquals(listOf(3L), search(cat = 4))
        assertEquals(listOf(4L, 3L, 2L, 1L), search())
    }

    @Test
    fun search_takes_percent_and_underscore_as_plain_text() {
        runBlocking {
            db.txnDao().insertAll(
                listOf(
                    Txn(5, 20_000, TxType.EXPENSE, 5_000, 3, note = "sale 50% off"),
                    Txn(6, 20_000, TxType.EXPENSE, 6_000, 3, note = "room 507"),
                    Txn(7, 20_000, TxType.EXPENSE, 7_000, 3, note = "a_b"),
                    Txn(8, 20_000, TxType.EXPENSE, 8_000, 3, note = "axb"),
                ),
            )
        }
        assertEquals(listOf(5L), search("50%")) // as a wildcard it would also find "room 507"
        assertEquals(listOf(7L), search("a_b")) // as a wildcard it would also find "axb"
        assertEquals(listOf(5L), search("%")) // as a wildcard it would find every row
        assertEquals(1, totals("50%").rowCount)
    }

    @Test
    fun search_totals_cover_every_match_not_only_the_listed_rows() {
        // the list stops at the limit ...
        val listed = runBlocking {
            db.txnDao().search("", "", TxType.EXPENSE, null, Long.MIN_VALUE, Long.MAX_VALUE, 2).first().map { it.id }
        }
        assertEquals(listOf(4L, 3L), listed)
        // ... the totals do not. The 145.000 own transfer is a row, but not money.
        assertEquals(SearchTotals(rowCount = 3, income = 0, expense = 75_000), totals(type = TxType.EXPENSE))
        assertEquals(SearchTotals(rowCount = 4, income = 10_000_000, expense = 75_000), totals())
        assertEquals(SearchTotals(rowCount = 2, income = 0, expense = 45_000), totals("food"))
        assertEquals(SearchTotals(rowCount = 0, income = 0, expense = 0), totals("no such note"))
    }

    @Test
    fun spending_by_category_skips_own_transfers() = runBlocking {
        val totals = db.txnDao().observeSpendingByCategory(0, 10_000).first().associate { it.categoryId to it.total }
        assertEquals(mapOf(3L to 45_000L, 4L to 30_000L), totals)
    }

    @Test
    fun category_usage_counts_transactions_and_repeating() = runBlocking {
        db.recurringDao().insert(Recurring(amount = 1, type = TxType.EXPENSE, categoryId = 4, dayOfMonth = 1, startMonth = 1))
        assertEquals(2, db.categoryDao().usage(3))
        assertEquals(2, db.categoryDao().usage(4))
        assertEquals(1, db.categoryDao().countSameName(TxType.EXPENSE, "FOOD", exceptId = 0))
    }

    @Test
    fun net_between_is_half_open_and_skips_own_transfers() = runBlocking {
        val dao = db.txnDao()
        assertEquals(9_925_000L, dao.netBetween(0, 10_000))
        assertEquals(-45_000L, dao.netBetween(2_000, 3_000)) // from inclusive, to exclusive
        assertEquals(0L, dao.netBetween(4_000, 5_000)) // only an own transfer
        assertEquals(0L, dao.netBetween(5_000, 1_000)) // reversed range
    }

    @Test
    fun get_between_keeps_own_transfers_in_time_order() = runBlocking {
        val dao = db.txnDao()
        assertEquals(listOf(2L, 3L), dao.getBetween(2_000, 4_000).map { it.id })
        assertEquals(listOf(4L), dao.getBetween(4_000, 5_000).map { it.id })
        assertEquals(emptyList<Long>(), dao.getBetween(5_000, 1_000).map { it.id })
    }
}

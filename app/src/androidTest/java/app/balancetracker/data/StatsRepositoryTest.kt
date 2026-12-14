package app.balancetracker.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.balancetracker.data.db.AppDatabase
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import app.balancetracker.data.stats.PeriodData
import app.balancetracker.data.stats.StatsRange
import app.balancetracker.data.stats.StatsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** One period for the Month / Year / Day sheets: opening sum + the period's rows, kept up to date. */
@RunWith(AndroidJUnit4::class)
class StatsRepositoryTest {
    private lateinit var db: AppDatabase
    private lateinit var stats: StatsRepository

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, AppDatabase::class.java).build()
        stats = StatsRepository(db)
        db.categoryDao().insertAll(listOf(Category(1, "Monthly income", TxType.INCOME, 0, 0), Category(3, "Food", TxType.EXPENSE, 0, 0)))
        db.txnDao().insertAll(
            listOf(
                Txn(1, 10_000_000, TxType.INCOME, 1_000, 1),
                Txn(2, 45_000, TxType.EXPENSE, 2_000, 3),
                Txn(3, 30_000, TxType.EXPENSE, 3_000, 3),
                Txn(4, 145_000, TxType.EXPENSE, 4_000, 3, excluded = true),
            ),
        )
    }

    @After
    fun tearDown() = db.close()

    private val range = StatsRange(startMillis = 0, fromMillis = 2_000, toMillis = 4_000)

    @Test
    fun load_sums_before_the_period_and_lists_its_rows() = runBlocking {
        val p = stats.load(range)
        assertEquals(10_000_000L, p.netBefore)
        assertEquals(listOf(2L, 3L), p.rows.map { it.id })
    }

    @Test
    fun observe_follows_inserts_inside_and_before_the_period() = runBlocking<Unit> {
        withTimeout(10_000) {
            assertEquals(listOf(2L, 3L), stats.observe(range).first().rows.map { it.id })
            db.txnDao().insert(Txn(9, 5_000, TxType.EXPENSE, 2_500, 3))
            stats.observe(range).first { p -> p.rows.any { it.id == 9L } && p.netBefore == 10_000_000L }
            db.txnDao().insert(Txn(10, 7, TxType.EXPENSE, 1_500, 3))
            val p: PeriodData = stats.observe(range).first { it.netBefore == 10_000_000L - 7 }
            assertEquals(listOf(2L, 9L, 3L), p.rows.map { it.id })
        }
    }
}

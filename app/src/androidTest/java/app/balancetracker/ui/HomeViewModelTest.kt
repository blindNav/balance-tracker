package app.balancetracker.ui

import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.balancetracker.data.AppSettings
import app.balancetracker.data.LoanSummary
import app.balancetracker.data.db.AppDatabase
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import app.balancetracker.ui.home.HomeViewModel
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId

/**
 * Home with a date the test controls and a real (in-memory) database: "Today", "This month" and the
 * budgets move to the new day / month when the date changes while the screen stays open.
 */
@RunWith(AndroidJUnit4::class)
class HomeViewModelTest {
    private lateinit var db: AppDatabase
    private val dec31 = LocalDate.of(2026, 12, 31)
    private val jan1 = dec31.plusDays(1)

    private fun noon(date: LocalDate) = date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, AppDatabase::class.java).build()
        db.categoryDao().insertAll(listOf(Category(3, "Food", TxType.EXPENSE, 0, 0, monthlyBudget = 100_000)))
        db.txnDao().insertAll(
            listOf(
                Txn(1, 45_000, TxType.EXPENSE, noon(dec31), 3),
                Txn(2, 30_000, TxType.EXPENSE, noon(jan1), 3),
            ),
        )
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun today_this_month_and_budgets_follow_the_date() = runBlocking<Unit> {
        val dates = MutableStateFlow(dec31)
        val settings = flowOf(AppSettings(initialBalance = 1_000_000, initialBalanceEpochDay = dec31.toEpochDay()))
        val vm = HomeViewModel(db.txnDao(), db.categoryDao().observeAll(), settings, dates, flowOf(LoanSummary(emptyList())), flowOf(emptyMap()))
        try {
            // each first { } fails the test with a timeout if the value never arrives
            withTimeout(10_000) {
                vm.todayTotals.first { it.expense == 45_000L }
                vm.thisMonth.first { it.expense == 45_000L }
                vm.budgets.first { it.singleOrNull()?.spent == 45_000L }

                dates.value = jan1 // midnight passed, and a new month began

                vm.todayTotals.first { it.expense == 30_000L }
                vm.thisMonth.first { it.expense == 30_000L }
                vm.budgets.first { it.singleOrNull()?.spent == 30_000L }
                // the balance does not depend on the date: both days count
                vm.balance.first { it == 925_000L }
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }
}

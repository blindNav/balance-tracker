package app.balancetracker.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.balancetracker.data.db.Account
import app.balancetracker.data.db.AppDatabase
import app.balancetracker.data.db.BankLoan
import app.balancetracker.data.db.BankLoanPart
import app.balancetracker.data.db.BankLoanRate
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.LoanKind
import app.balancetracker.data.db.LoanTotals
import app.balancetracker.data.db.MAIN_ACCOUNT_ID
import app.balancetracker.data.db.Person
import app.balancetracker.data.db.Recurring
import app.balancetracker.data.db.RepaymentMethod
import app.balancetracker.data.db.SearchTotals
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import app.balancetracker.data.db.escapeLike
import app.balancetracker.data.db.transferTxn
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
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

    private fun search(text: String = "", digits: String = "", type: TxType? = null, cat: Long? = null, loans: Boolean = false, account: Long? = null) = runBlocking {
        db.txnDao().search(escapeLike(text), digits, type, loans, cat, account, Long.MIN_VALUE, Long.MAX_VALUE, 100).first().map { it.id }
    }

    private fun totals(text: String = "", type: TxType? = null, loans: Boolean = false, account: Long? = null) = runBlocking {
        db.txnDao().searchTotals(escapeLike(text), "", type, loans, null, account, Long.MIN_VALUE, Long.MAX_VALUE).first()
    }

    /** People Chi (2) and Bình (5); lent Chi 500k, Chi paid back 200k; borrowed 1M from Bình, paid back 300k. */
    private fun addLoans() = runBlocking {
        db.personDao().insertAllKeepIds(listOf(Person(2, "Chi", initialLent = 50_000), Person(5, "Bình", initialDebt = 7_000)))
        db.txnDao().insertAll(
            listOf(
                Txn(10, 500_000, TxType.EXPENSE, 1_500, null, loan = LoanKind.LEND, personId = 2),
                Txn(11, 200_000, TxType.INCOME, 2_500, null, loan = LoanKind.LENT_REPAID, personId = 2),
                Txn(12, 1_000_000, TxType.INCOME, 3_500, null, loan = LoanKind.BORROW, personId = 5),
                Txn(13, 300_000, TxType.EXPENSE, 4_500, null, loan = LoanKind.DEBT_REPAID, personId = 5),
            ),
        )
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
            db.txnDao().search("", "", TxType.EXPENSE, false, null, null, Long.MIN_VALUE, Long.MAX_VALUE, 2).first().map { it.id }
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
    fun running_balances_follow_backdating_timestamp_ties_delete_and_undo() = runBlocking {
        val repo = TransactionsRepository(db, flowOf(BalanceStart(100_000, -1)))
        val dao = db.txnDao()
        suspend fun balances() = dao.rowsFrom(Long.MIN_VALUE).map { it.balanceAfter }
        repo.rebuild()
        repo.save(Txn(amount = 5_000, type = TxType.INCOME, timestamp = 2_000, categoryId = 1))
        assertEquals(listOf(10_100_000L, 10_055_000L, 10_060_000L, 10_030_000L, 10_030_000L), balances())
        val saved = dao.byId(5)!!
        repo.save(saved.copy(timestamp = 5_000, amount = 20_000))
        assertEquals(listOf(10_100_000L, 10_055_000L, 10_025_000L, 10_025_000L, 10_045_000L), balances())
        repo.delete(dao.byId(5)!!)
        assertEquals(listOf(10_100_000L, 10_055_000L, 10_025_000L, 10_025_000L), balances())
        repo.insertAll(listOf(saved.copy(balanceAfter = -1)))
        assertEquals(10_060_000L, dao.byId(5)!!.balanceAfter)
        repo.delete(dao.byId(2)!!)
        assertEquals(listOf(10_100_000L, 10_105_000L, 10_075_000L, 10_075_000L), balances())
    }

    @Test
    fun replacing_or_deleting_a_loan_payment_updates_later_balances() = runBlocking {
        val repo = TransactionsRepository(db, flowOf(BalanceStart(0, -1)))
        val loans = BankLoansRepository(db, repo)
        val loan = BankLoan(7, "Car", principal = 100_000, startEpochDay = 0, termMonths = 2,
            method = RepaymentMethod.ANNUITY, firstDueEpochDay = 31)
        db.bankLoanDao().insert(loan)
        repo.rebuild()
        loans.recordPayment(loan, 1, 2_500, 1, 50_000, 2_000, 500, null)
        assertEquals(listOf(9_905_000L, 9_903_000L, 9_902_500L), loans.paymentRows(7, 1).map { it.balanceAfter })
        assertEquals(9_872_500L, db.txnDao().byId(4)!!.balanceAfter)
        loans.recordPayment(loan, 1, 3_500, 1, 55_000, 0, 0, null)
        assertEquals(9_925_000L, db.txnDao().byId(3)!!.balanceAfter)
        assertEquals(9_870_000L, db.txnDao().byId(4)!!.balanceAfter)
        loans.deletePayment(7, 1)
        assertEquals(9_925_000L, db.txnDao().byId(4)!!.balanceAfter)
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

    @Test
    fun loans_move_the_balance_but_not_income_or_spending() = runBlocking {
        addLoans()
        val dao = db.txnDao()
        // balance: 9.925.000 before + (-500k + 200k + 1M - 300k)
        assertEquals(9_925_000L + 400_000L, dao.netBetween(0, 10_000))
        assertEquals(9_925_000L + 400_000L, dao.observeNetSince(0).first())
        // income / spending and budgets ignore them
        assertEquals(10_000_000L to 75_000L, dao.observeTotals(0, 10_000).first().let { it.income to it.expense })
        assertEquals(mapOf(3L to 45_000L, 4L to 30_000L), dao.observeSpendingByCategory(0, 10_000).first().associate { it.categoryId to it.total })
    }

    @Test
    fun loan_totals_per_person() = runBlocking {
        addLoans()
        val totals = db.txnDao().observeLoanTotals().first().sortedBy { it.personId }
        assertEquals(
            listOf(LoanTotals(2, lent = 500_000, lentRepaid = 200_000, borrowed = 0, debtRepaid = 0), LoanTotals(5, 0, 0, 1_000_000, 300_000)),
            totals,
        )
        val summary = LoanSummary.of(db.personDao().getAll(), totals)
        assertEquals(50_000L + 300_000L, summary.totalLent)
        assertEquals(7_000L + 700_000L, summary.totalDebt)
        assertEquals(listOf(11L, 10L), db.txnDao().observeByPerson(2).first().map { it.id })
        assertEquals(2, db.personDao().usage(5))
        assertEquals(1, db.personDao().countSameName("CHI", exceptId = 0))
    }

    @Test
    fun search_finds_loans_by_person_and_keeps_them_out_of_type_filters() {
        addLoans()
        assertEquals(listOf(11L, 10L), search("chi"))
        assertEquals(listOf(13L, 12L, 11L, 10L), search(loans = true))
        assertEquals(listOf(4L, 3L, 2L), search(type = TxType.EXPENSE)) // no lent / debt entries
        // rows, but not income or spending
        assertEquals(SearchTotals(rowCount = 4, income = 0, expense = 0), totals(loans = true))
        assertEquals(SearchTotals(rowCount = 8, income = 10_000_000, expense = 75_000), totals())
    }

    @Test
    fun deleting_a_person_keeps_their_entries() = runBlocking {
        addLoans()
        db.personDao().delete(db.personDao().getAll().first { it.id == 2L })
        assertEquals(listOf(null, null), db.txnDao().getAll().filter { it.id in 10L..11L }.map { it.personId })
        // still counted, as "unknown person"
        val summary = LoanSummary.of(db.personDao().getAll(), db.txnDao().observeLoanTotals().first())
        assertEquals(300_000L, summary.totalLent)
        assertEquals(null, summary.people.last().person)
    }

    /** Bank (2) gets 2M from the main account and spends 100k; Cash (3) gets 300k from the bank. */
    private fun addAccounts() = runBlocking {
        db.accountDao().insertAllKeepIds(listOf(Account(MAIN_ACCOUNT_ID, ""), Account(2, "Bank", initialBalance = 1_000), Account(3, "Cash")))
        db.txnDao().insertAll(
            listOf(
                transferTxn(20, 2_000_000, 5_000, fromAccountId = MAIN_ACCOUNT_ID, toAccountId = 2, note = null),
                Txn(21, 100_000, TxType.EXPENSE, 6_000, 3, accountId = 2),
                transferTxn(22, 300_000, 7_000, fromAccountId = 2, toAccountId = 3, note = "ATM"),
            ),
        )
    }

    @Test
    fun transfers_move_money_between_accounts_but_not_the_balance() = runBlocking {
        addAccounts()
        val dao = db.txnDao()
        val nets = dao.observeAccountNets(0).first().associate { it.accountId to it.net }
        // main: 10M - 45k - 30k (the 145k own transfer is not counted) - 2M to the bank
        assertEquals(mapOf(MAIN_ACCOUNT_ID to 7_925_000L, 2L to 1_600_000L, 3L to 300_000L), nets)
        // the accounts add up to the balance: the transfers cancel out
        assertEquals(dao.observeNetSince(0).first(), nets.values.sum())
        assertEquals(9_825_000L, dao.netBetween(0, 10_000))
        // income / spending ignore the transfers
        assertEquals(10_000_000L to 175_000L, dao.observeTotals(0, 10_000).first().let { it.income to it.expense })
        // the start date applies per account too
        assertEquals(mapOf(2L to -400_000L, 3L to 300_000L), dao.observeAccountNets(6_000).first().associate { it.accountId to it.net })
        assertEquals(1_000L, db.accountDao().initialSum())
    }

    @Test
    fun account_filter_finds_its_entries_and_transfers_to_it() {
        addAccounts()
        assertEquals(listOf(22L, 21L, 20L), search(account = 2))
        assertEquals(listOf(22L), search(account = 3))
        assertEquals(listOf(20L, 4L, 3L, 2L, 1L), search(account = MAIN_ACCOUNT_ID))
        // transfers are rows, not money
        assertEquals(SearchTotals(rowCount = 3, income = 0, expense = 100_000), totals(account = 2))
    }

    @Test
    fun account_usage_counts_transfers_and_repeating() = runBlocking {
        addAccounts()
        db.recurringDao().insert(Recurring(amount = 1, type = TxType.EXPENSE, categoryId = 4, dayOfMonth = 1, startMonth = 1, accountId = 3))
        assertEquals(3, db.accountDao().usage(2))
        assertEquals(2, db.accountDao().usage(3))
        assertEquals(1, db.accountDao().countSameName("bank", exceptId = 0))
    }

    @Test
    fun bank_loan_rows_are_not_a_persons_debt_and_are_found_by_loan_name() = runBlocking {
        db.personDao().insert(Person(1, "Lan"))
        db.txnDao().insert(Txn(10, 500_000, TxType.INCOME, 5_000, null, loan = LoanKind.BORROW, personId = 1))
        db.bankLoanDao().insert(
            BankLoan(id = 7, name = "Car loan", principal = 300_000_000, startEpochDay = 0, termMonths = 60, method = RepaymentMethod.ANNUITY, firstDueEpochDay = 31),
        )
        db.bankLoanDao().insertRates(listOf(BankLoanRate(loanId = 7, fromEpochDay = 0, annualRateBp = 900)))
        db.txnDao().insertAll(
            listOf(
                Txn(11, 300_000_000, TxType.INCOME, 6_000, null, loan = LoanKind.BORROW, bankLoanId = 7, loanPart = BankLoanPart.DISBURSEMENT),
                Txn(12, 4_000_000, TxType.EXPENSE, 7_000, null, loan = LoanKind.DEBT_REPAID, bankLoanId = 7, loanPart = BankLoanPart.PRINCIPAL, installmentNo = 1),
                Txn(13, 2_250_000, TxType.EXPENSE, 7_000, 4, bankLoanId = 7, loanPart = BankLoanPart.INTEREST, installmentNo = 1),
            ),
        )
        // only Lan's entry is a person's debt
        assertEquals(listOf(LoanTotals(1, 0, 0, 500_000, 0)), db.txnDao().observeLoanTotals().first())
        // the balance counts all of them; interest is spending
        assertEquals(10_000_000L - 45_000 - 30_000 + 500_000 + 300_000_000 - 4_000_000 - 2_250_000, db.txnDao().observeNetSince(Long.MIN_VALUE).first())
        assertEquals(30_000L + 45_000 + 2_250_000, db.txnDao().observeTotals(Long.MIN_VALUE, Long.MAX_VALUE).first().expense)
        assertEquals(listOf(13L, 12L, 11L), search("car"))
        assertEquals(listOf(11L, 12L, 13L), db.txnDao().observeBankLoanRows().first().map { it.id })

        db.txnDao().deleteInstallment(7, 1)
        assertEquals(listOf(11L), db.txnDao().bankLoanRows(7).map { it.id })
        // deleting a loan's rates follows the loan (cascade)
        db.txnDao().deleteBankLoanRows(7)
        db.bankLoanDao().delete(db.bankLoanDao().byId(7)!!)
        assertEquals(0, db.bankLoanDao().getAllRates().size)
    }
}

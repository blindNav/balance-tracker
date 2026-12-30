package app.balancetracker.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY type DESC, sortOrder, name")
    fun observeAll(): Flow<List<Category>>

    @Query("SELECT COUNT(*) FROM categories")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<Category>)

    @Query("SELECT * FROM categories ORDER BY id")
    suspend fun getAll(): List<Category>

    @Insert
    suspend fun insert(c: Category): Long

    @Update
    suspend fun update(c: Category)

    @Delete
    suspend fun delete(c: Category)

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM categories WHERE type = :type")
    suspend fun maxSortOrder(type: TxType): Int

    @Query("SELECT COUNT(*) FROM categories WHERE type = :type AND name = :name COLLATE NOCASE AND id != :exceptId")
    suspend fun countSameName(type: TxType, name: String, exceptId: Long): Int

    /** Transactions + repeating entries that use the category. */
    @Query(
        """
        SELECT (SELECT COUNT(*) FROM transactions WHERE categoryId = :id) +
               (SELECT COUNT(*) FROM recurring WHERE categoryId = :id)
        """,
    )
    suspend fun usage(id: Long): Int

    /** For restore: rows keep their ids. */
    @Insert
    suspend fun insertAllKeepIds(items: List<Category>)

    @Query("DELETE FROM categories")
    suspend fun deleteAll()
}

/** Spending of one category in a period. */
data class CategoryTotal(val categoryId: Long?, val total: Long)

/** Income and spending totals for a time range (own transfers and lent / debt entries left out). */
data class Totals(val income: Long, val expense: Long)

/** A History search as a whole: how many rows match, and their totals (own transfers and lent / debt entries count as rows, not as money). */
data class SearchTotals(val rowCount: Int, val income: Long, val expense: Long)

/** The rows a History search matches; shared by [TxnDao.search] and [TxnDao.searchTotals]. */
private const val SEARCH_FROM_WHERE = """
        FROM transactions t
          LEFT JOIN categories c ON c.id = t.categoryId
          LEFT JOIN people p ON p.id = t.personId
          LEFT JOIN bank_loans b ON b.id = t.bankLoanId
        WHERE (:text = '' OR t.note LIKE '%' || :text || '%' ESCAPE '\' OR c.name LIKE '%' || :text || '%' ESCAPE '\'
                 OR p.name LIKE '%' || :text || '%' ESCAPE '\' OR b.name LIKE '%' || :text || '%' ESCAPE '\')
          AND (:digits = '' OR CAST(t.amount AS TEXT) LIKE '%' || :digits || '%')
          AND (:type IS NULL OR (t.type = :type AND t.loan IS NULL AND t.toAccountId IS NULL))
          AND (:loans = 0 OR t.loan IS NOT NULL)
          AND (:categoryId IS NULL OR t.categoryId = :categoryId)
          AND (:accountId IS NULL OR t.accountId = :accountId OR t.toAccountId = :accountId)
          AND t.timestamp >= :fromMillis AND t.timestamp < :toMillis
"""

/**
 * Makes [text] plain text inside a `LIKE … ESCAPE '\'` pattern: without it "50%" would match
 * every note that contains "50", and "_" any single character.
 */
fun escapeLike(text: String): String = text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

/** Partial update so recalculation never changes a transaction's other fields. */
data class TxnBalance(val id: Long, val balanceAfter: Long?)

@Dao
interface TxnDao {
    @Update(entity = Txn::class)
    suspend fun updateBalances(changes: List<TxnBalance>)

    @Query("SELECT * FROM transactions WHERE timestamp >= :fromMillis ORDER BY timestamp, id")
    suspend fun rowsFrom(fromMillis: Long): List<Txn>

    /** The last row in [fromMillis, beforeMillis), in the order running balances are added up. */
    @Query(
        """
        SELECT id, balanceAfter FROM transactions WHERE timestamp >= :fromMillis AND timestamp < :beforeMillis
        ORDER BY timestamp DESC, id DESC LIMIT 1
        """,
    )
    suspend fun lastBalanceBefore(fromMillis: Long, beforeMillis: Long): TxnBalance?

    @Query("SELECT EXISTS(SELECT 1 FROM transactions WHERE timestamp >= :fromMillis AND balanceAfter IS NULL)")
    suspend fun hasMissingBalance(fromMillis: Long): Boolean

    /** What the stored running balances were worked out from; null = never (or not since the update that added it). */
    @Query("SELECT * FROM balance_state")
    suspend fun balanceState(): BalanceState?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun setBalanceState(state: BalanceState)

    @Insert
    suspend fun insert(txn: Txn): Long

    @Update
    suspend fun update(txn: Txn)

    @Delete
    suspend fun delete(txn: Txn)

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun byId(id: Long): Txn?

    @Query("SELECT * FROM transactions ORDER BY timestamp DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<Txn>>

    /**
     * Income − spending of counted rows (own transfers left out, lent / debt entries in) in [fromMillis, toMillis).
     * 0 when nothing matches, also when from >= to. Opening balances for StatsRepository.
     */
    @Query(
        """
        SELECT COALESCE(SUM(CASE WHEN type = 'INCOME' THEN amount ELSE -amount END), 0)
        FROM transactions
        WHERE excluded = 0 AND timestamp >= :fromMillis AND timestamp < :toMillis
        """,
    )
    suspend fun netBetween(fromMillis: Long, toMillis: Long): Long

    /** Every row in [fromMillis, toMillis), own transfers too, oldest first (rows of one day / month / year). */
    @Query("SELECT * FROM transactions WHERE timestamp >= :fromMillis AND timestamp < :toMillis ORDER BY timestamp, id")
    suspend fun getBetween(fromMillis: Long, toMillis: Long): List<Txn>

    /**
     * History search. [text] matches note, category, person or bank-loan name ('' = any) and must be passed
     * through [escapeLike]; [digits] matches the amount ('' = ignore); [type] / [categoryId] null =
     * any ([type] set = only income / spending, no lent / debt entries or transfers); [loans] = only lent / debt
     * entries; [accountId] null = any account (set = entries of that account, transfers to it too).
     * Newest first, at most [limit] rows.
     */
    @Query("SELECT t.* $SEARCH_FROM_WHERE ORDER BY t.timestamp DESC, t.id DESC LIMIT :limit")
    fun search(
        text: String,
        digits: String,
        type: TxType?,
        loans: Boolean,
        categoryId: Long?,
        accountId: Long?,
        fromMillis: Long,
        toMillis: Long,
        limit: Int,
    ): Flow<List<Txn>>

    /**
     * Count and totals of every row [search] matches with the same arguments, not only the first [search] rows.
     * Rows before [countedFromMillis] (the tracking start) are rows, not money.
     */
    @Query(
        """
        SELECT COUNT(*) AS rowCount,
          COALESCE(SUM(CASE WHEN t.excluded = 0 AND t.loan IS NULL AND t.timestamp >= :countedFromMillis AND t.type = 'INCOME' THEN t.amount ELSE 0 END), 0) AS income,
          COALESCE(SUM(CASE WHEN t.excluded = 0 AND t.loan IS NULL AND t.timestamp >= :countedFromMillis AND t.type = 'EXPENSE' THEN t.amount ELSE 0 END), 0) AS expense
        $SEARCH_FROM_WHERE
        """,
    )
    fun searchTotals(
        text: String,
        digits: String,
        type: TxType?,
        loans: Boolean,
        categoryId: Long?,
        accountId: Long?,
        fromMillis: Long,
        toMillis: Long,
        countedFromMillis: Long,
    ): Flow<SearchTotals>

    @Query("SELECT * FROM transactions ORDER BY id")
    suspend fun getAll(): List<Txn>

    /** For restore: rows keep their ids. */
    @Insert
    suspend fun insertAll(items: List<Txn>)

    @Query("DELETE FROM transactions")
    suspend fun deleteAll()

    /** Net change since [fromMillis]; excluded rows (own-account transfers) are left out, lent / debt entries count. */
    @Query(
        """
        SELECT COALESCE(SUM(CASE WHEN type = 'INCOME' THEN amount ELSE -amount END), 0)
        FROM transactions
        WHERE excluded = 0 AND timestamp >= :fromMillis
        """,
    )
    fun observeNetSince(fromMillis: Long): Flow<Long>

    @Query(
        """
        SELECT
          COALESCE(SUM(CASE WHEN type = 'INCOME' THEN amount ELSE 0 END), 0) AS income,
          COALESCE(SUM(CASE WHEN type = 'EXPENSE' THEN amount ELSE 0 END), 0) AS expense
        FROM transactions
        WHERE excluded = 0 AND loan IS NULL AND timestamp >= :fromMillis AND timestamp < :toMillis
        """,
    )
    fun observeTotals(fromMillis: Long, toMillis: Long): Flow<Totals>

    @Query(
        """
        SELECT categoryId, SUM(amount) AS total FROM transactions
        WHERE type = 'EXPENSE' AND excluded = 0 AND loan IS NULL AND timestamp >= :fromMillis AND timestamp < :toMillis
        GROUP BY categoryId
        """,
    )
    fun observeSpendingByCategory(fromMillis: Long, toMillis: Long): Flow<List<CategoryTotal>>

    /** Lent / debt entries per person, of any date (the start date limits only the balance). Bank-loan rows are not a person's. */
    @Query(
        """
        SELECT personId,
          COALESCE(SUM(CASE WHEN loan = 'LEND' THEN amount ELSE 0 END), 0) AS lent,
          COALESCE(SUM(CASE WHEN loan = 'LENT_REPAID' THEN amount ELSE 0 END), 0) AS lentRepaid,
          COALESCE(SUM(CASE WHEN loan = 'BORROW' THEN amount ELSE 0 END), 0) AS borrowed,
          COALESCE(SUM(CASE WHEN loan = 'DEBT_REPAID' THEN amount ELSE 0 END), 0) AS debtRepaid
        FROM transactions
        WHERE loan IS NOT NULL AND excluded = 0 AND bankLoanId IS NULL
        GROUP BY personId
        """,
    )
    fun observeLoanTotals(): Flow<List<LoanTotals>>

    /**
     * Each account's change since [fromMillis]: its counted entries (own transfers marked "not
     * counted" left out, lent / debt entries in), minus transfers out of it, plus transfers into it.
     * Accounts without entries are missing.
     */
    @Query(
        """
        SELECT id AS accountId, SUM(net) AS net FROM (
          SELECT accountId AS id,
            CASE WHEN toAccountId IS NOT NULL THEN -amount
                 WHEN excluded = 0 THEN (CASE WHEN type = 'INCOME' THEN amount ELSE -amount END)
                 ELSE 0 END AS net
          FROM transactions WHERE timestamp >= :fromMillis
          UNION ALL
          SELECT toAccountId AS id, amount AS net FROM transactions WHERE toAccountId IS NOT NULL AND timestamp >= :fromMillis
        ) GROUP BY id
        """,
    )
    fun observeAccountNets(fromMillis: Long): Flow<List<AccountNet>>

    /** Every entry of one person, newest first. */
    @Query("SELECT * FROM transactions WHERE personId = :personId ORDER BY timestamp DESC, id DESC")
    fun observeByPerson(personId: Long): Flow<List<Txn>>

    /** Every row of every bank loan (money received, principal, interest, fees), oldest first. */
    @Query("SELECT * FROM transactions WHERE bankLoanId IS NOT NULL ORDER BY timestamp, id")
    fun observeBankLoanRows(): Flow<List<Txn>>

    @Query("SELECT * FROM transactions WHERE bankLoanId = :loanId ORDER BY timestamp, id")
    suspend fun bankLoanRows(loanId: Long): List<Txn>

    @Delete
    suspend fun deleteRows(rows: List<Txn>)
}

/** Sums of one person's lent / debt entries (personId null = entries whose person was deleted). */
data class LoanTotals(
    val personId: Long?,
    val lent: Long,
    val lentRepaid: Long,
    val borrowed: Long,
    val debtRepaid: Long,
)

/** Change of one account's balance (see [TxnDao.observeAccountNets]). */
data class AccountNet(val accountId: Long, val net: Long)

@Dao
interface AccountDao {
    /** Active accounts first, in their order; archived ones last. */
    @Query("SELECT * FROM accounts ORDER BY archived, sortOrder, id")
    fun observeAll(): Flow<List<Account>>

    @Insert
    suspend fun insert(a: Account): Long

    /** Adds [a] unless its id (or name) is taken: puts the main account back when it is missing. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfMissing(a: Account)

    @Update
    suspend fun update(a: Account)

    @Delete
    suspend fun delete(a: Account)

    @Query("SELECT COUNT(*) FROM accounts WHERE name = :name COLLATE NOCASE AND id != :exceptId")
    suspend fun countSameName(name: String, exceptId: Long): Int

    @Query("SELECT COALESCE(MAX(sortOrder), 0) FROM accounts")
    suspend fun maxSortOrder(): Int

    /** Transactions (transfers to it too), repeating entries and bank loans that use the account. */
    @Query(
        """
        SELECT (SELECT COUNT(*) FROM transactions WHERE accountId = :id OR toAccountId = :id) +
               (SELECT COUNT(*) FROM recurring WHERE accountId = :id) +
               (SELECT COUNT(*) FROM bank_loans WHERE accountId = :id)
        """,
    )
    suspend fun usage(id: Long): Int

    @Query("SELECT EXISTS(SELECT 1 FROM accounts WHERE id = :id)")
    suspend fun exists(id: Long): Boolean

    /** Starting balances of the accounts other than the main one (the main one's is in the settings, its row has 0). */
    @Query("SELECT COALESCE(SUM(initialBalance), 0) FROM accounts")
    fun observeInitialSum(): Flow<Long>

    @Query("SELECT COALESCE(SUM(initialBalance), 0) FROM accounts")
    suspend fun initialSum(): Long

    @Query("SELECT * FROM accounts ORDER BY id")
    suspend fun getAll(): List<Account>

    /** For restore: rows keep their ids. */
    @Insert
    suspend fun insertAllKeepIds(items: List<Account>)

    @Query("DELETE FROM accounts")
    suspend fun deleteAll()
}

@Dao
interface BankLoanDao {
    /** Open loans first (by start date), closed ones last. */
    @Query("SELECT * FROM bank_loans ORDER BY closed, startEpochDay, id")
    fun observeAll(): Flow<List<BankLoan>>

    /** Every rate of every loan, by loan and date. */
    @Query("SELECT * FROM bank_loan_rates ORDER BY loanId, fromEpochDay, id")
    fun observeAllRates(): Flow<List<BankLoanRate>>

    @Query("SELECT * FROM bank_loans WHERE id = :id")
    suspend fun byId(id: Long): BankLoan?

    @Query("SELECT * FROM bank_loan_rates WHERE loanId = :loanId ORDER BY fromEpochDay, id")
    suspend fun ratesOf(loanId: Long): List<BankLoanRate>

    @Insert
    suspend fun insert(l: BankLoan): Long

    @Update
    suspend fun update(l: BankLoan)

    @Delete
    suspend fun delete(l: BankLoan)

    @Query("SELECT COUNT(*) FROM bank_loans WHERE name = :name COLLATE NOCASE AND id != :exceptId")
    suspend fun countSameName(name: String, exceptId: Long): Int

    @Insert
    suspend fun insertRates(items: List<BankLoanRate>)

    @Query("DELETE FROM bank_loan_rates WHERE loanId = :loanId")
    suspend fun deleteRatesOf(loanId: Long)

    @Query("SELECT * FROM bank_loans ORDER BY id")
    suspend fun getAll(): List<BankLoan>

    @Query("SELECT * FROM bank_loan_rates ORDER BY id")
    suspend fun getAllRates(): List<BankLoanRate>

    /** For restore: rows keep their ids. */
    @Insert
    suspend fun insertAllKeepIds(items: List<BankLoan>)

    @Query("DELETE FROM bank_loans")
    suspend fun deleteAll()

    @Query("DELETE FROM bank_loan_rates")
    suspend fun deleteAllRates()
}

@Dao
interface PersonDao {
    @Query("SELECT * FROM people ORDER BY archived, name COLLATE NOCASE")
    fun observeAll(): Flow<List<Person>>

    @Insert
    suspend fun insert(p: Person): Long

    @Update
    suspend fun update(p: Person)

    @Delete
    suspend fun delete(p: Person)

    @Query("SELECT COUNT(*) FROM people WHERE name = :name COLLATE NOCASE AND id != :exceptId")
    suspend fun countSameName(name: String, exceptId: Long): Int

    /** Entries that name the person. */
    @Query("SELECT COUNT(*) FROM transactions WHERE personId = :id")
    suspend fun usage(id: Long): Int

    @Query("SELECT * FROM people ORDER BY id")
    suspend fun getAll(): List<Person>

    /** For restore: rows keep their ids. */
    @Insert
    suspend fun insertAllKeepIds(items: List<Person>)

    @Query("DELETE FROM people")
    suspend fun deleteAll()
}

@Dao
interface RecurringDao {
    @Query("SELECT * FROM recurring ORDER BY active DESC, dayOfMonth, id")
    fun observeAll(): Flow<List<Recurring>>

    @Query("SELECT * FROM recurring WHERE active = 1")
    suspend fun getActive(): List<Recurring>

    @Query("SELECT * FROM recurring WHERE id = :id")
    suspend fun byId(id: Long): Recurring?

    @Insert
    suspend fun insert(r: Recurring): Long

    @Update
    suspend fun update(r: Recurring)

    @Delete
    suspend fun delete(r: Recurring)

    @Query("SELECT * FROM recurring ORDER BY id")
    suspend fun getAll(): List<Recurring>

    /** For restore: rows keep their ids. */
    @Insert
    suspend fun insertAll(items: List<Recurring>)

    @Query("DELETE FROM recurring")
    suspend fun deleteAll()
}

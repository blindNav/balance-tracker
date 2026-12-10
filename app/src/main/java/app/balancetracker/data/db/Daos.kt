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

    /** For restore: rows keep their ids. */
    @Insert
    suspend fun insertAllKeepIds(items: List<Category>)

    @Query("DELETE FROM categories")
    suspend fun deleteAll()
}

/** Income and spending totals for a time range (excluded rows left out). */
data class Totals(val income: Long, val expense: Long)

@Dao
interface TxnDao {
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

    /** Everything that counts toward the balance (input for BalanceCalculator). */
    @Query("SELECT * FROM transactions WHERE excluded = 0 AND timestamp >= :fromMillis ORDER BY timestamp, id")
    fun observeCountedSince(fromMillis: Long): Flow<List<Txn>>

    /** All rows in [fromMillis, toMillis), including excluded ones (for the day view). */
    @Query("SELECT * FROM transactions WHERE timestamp >= :fromMillis AND timestamp < :toMillis ORDER BY timestamp, id")
    fun observeBetween(fromMillis: Long, toMillis: Long): Flow<List<Txn>>

    @Query("SELECT * FROM transactions ORDER BY id")
    suspend fun getAll(): List<Txn>

    /** For restore: rows keep their ids. */
    @Insert
    suspend fun insertAll(items: List<Txn>)

    @Query("DELETE FROM transactions")
    suspend fun deleteAll()

    /** Net change since [fromMillis]; excluded rows (own-account transfers) are left out. */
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
        WHERE excluded = 0 AND timestamp >= :fromMillis AND timestamp < :toMillis
        """,
    )
    fun observeTotals(fromMillis: Long, toMillis: Long): Flow<Totals>
}

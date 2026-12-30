package app.balancetracker.data

import androidx.room.withTransaction
import app.balancetracker.data.db.AppDatabase
import app.balancetracker.data.db.Txn
import app.balancetracker.data.db.TxnBalance
import app.balancetracker.data.db.signedAmount
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.time.ZoneId

/** Save entries and their running totals in one Room transaction, including any later rows they change. */
class TransactionsRepository(
    private val db: AppDatabase,
    private val mainStart: Flow<BalanceStart>,
) {
    private val dao = db.txnDao()

    suspend fun save(row: Txn) = db.withTransaction {
        val old = if (row.id == 0L) null else dao.byId(row.id)
        if (row.id == 0L) dao.insert(row) else dao.update(row)
        recalculateFrom(minOf(row.timestamp, old?.timestamp ?: row.timestamp))
    }

    /** Also used for Undo, which inserts a row with its original id. */
    suspend fun insertAll(rows: List<Txn>) = db.withTransaction {
        if (rows.isEmpty()) return@withTransaction
        dao.insertAll(rows)
        recalculateFrom(rows.minOf { it.timestamp })
    }

    suspend fun delete(row: Txn) = db.withTransaction {
        val stored = dao.byId(row.id) ?: return@withTransaction
        dao.delete(stored)
        recalculateFrom(stored.timestamp)
    }

    /** Replace or remove a payment. With no installment number, remove the whole loan's history. */
    suspend fun replaceLoanRows(loanId: Long, installment: Int?, rows: List<Txn> = emptyList()) = db.withTransaction {
        val old = dao.bankLoanRows(loanId).firstOrNull { installment == null || it.installmentNo == installment }
        if (installment == null) dao.deleteBankLoanRows(loanId) else dao.deleteInstallment(loanId, installment)
        if (rows.isNotEmpty()) dao.insertAll(rows)
        val from = listOfNotNull(old?.timestamp, rows.minOfOrNull { it.timestamp }).minOrNull()
        if (from != null) recalculateFrom(from)
    }

    /** Idempotent backfill after migration, or when the opening balances or tracking date change. */
    suspend fun rebuild() = db.withTransaction { recalculateFrom(Long.MIN_VALUE) }

    private suspend fun recalculateFrom(from: Long) {
        db.recalculateBalances(mainStart.first(), from)
    }
}

/** Called inside the write transaction. Restore supplies the file's settings before DataStore is updated. */
internal suspend fun AppDatabase.recalculateBalances(main: BalanceStart, from: Long = Long.MIN_VALUE) {
    val dao = txnDao()
    val start = main.startMillis(ZoneId.systemDefault())
    // Use the same opening sum as Stats. A normal append only needs to load the new timestamp's rows.
    val opening = main.initialBalance?.let { it + accountDao().initialSum() + dao.netBetween(start, from) }
    val changes = balanceChanges(dao.rowsFrom(from), start, opening)
    if (changes.isNotEmpty()) dao.updateBalances(changes)
}

/** Rows are in (timestamp, id) order. Excluded rows show the unchanged total. */
internal fun balanceChanges(rows: List<Txn>, start: Long, opening: Long?): List<TxnBalance> = buildList {
    var running = opening
    for (row in rows) {
        val after = if (row.timestamp < start) null else {
            if (!row.excluded) running = running?.plus(row.signedAmount)
            running
        }
        if (after != row.balanceAfter) add(TxnBalance(row.id, after))
    }
}

package app.balancetracker.data

import androidx.room.withTransaction
import app.balancetracker.data.db.AppDatabase
import app.balancetracker.data.db.BalanceState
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

    /**
     * Replace or remove a payment. With no installment number, remove the whole loan's history.
     * A part that stays keeps its row and id, so its place among rows of the same time does not change.
     */
    suspend fun replaceLoanRows(loanId: Long, installment: Int?, rows: List<Txn> = emptyList()) = db.withTransaction {
        val old = dao.bankLoanRows(loanId).filter { installment == null || it.installmentNo == installment }
        val gone = old.toMutableList()
        for (row in rows) {
            val same = gone.firstOrNull { it.loanPart == row.loanPart }
            if (same == null) {
                dao.insert(row)
            } else {
                gone -= same
                dao.update(row.copy(id = same.id, balanceAfter = same.balanceAfter))
            }
        }
        dao.deleteRows(gone)
        val from = (old + rows).minOfOrNull { it.timestamp }
        if (from != null) recalculateFrom(from)
    }

    /**
     * Idempotent backfill after migration, or when the opening balances or tracking date change.
     * Reads no transactions into memory when the stored balances are already right.
     */
    suspend fun rebuild() = db.withTransaction {
        val current = db.currentBalanceState(mainStart.first())
        val upToDate = dao.balanceState() == current && (current.opening == null || !dao.hasMissingBalance(current.startMillis))
        if (!upToDate) recalculateFrom(Long.MIN_VALUE)
    }

    private suspend fun recalculateFrom(from: Long) {
        db.recalculateBalances(mainStart.first(), from)
    }
}

/** What running balances start from now: the opening sum is the same as in Stats. */
private suspend fun AppDatabase.currentBalanceState(main: BalanceStart) = BalanceState(
    opening = main.initialBalance?.plus(accountDao().initialSum()),
    startMillis = main.startMillis(ZoneId.systemDefault()),
)

/**
 * Called inside the write transaction. Restore supplies the file's settings before DataStore is updated.
 * Recalculates the rows from [from] on, continuing from the balance stored before them. When the stored
 * balances were worked out from another opening sum or start, or that balance is missing, every row.
 */
internal suspend fun AppDatabase.recalculateBalances(main: BalanceStart, from: Long = Long.MIN_VALUE) {
    val dao = txnDao()
    val state = currentBalanceState(main)
    val known = dao.balanceState() == state
    var first = if (known) from else Long.MIN_VALUE
    var opening = state.opening
    if (opening != null) {
        val before = dao.lastBalanceBefore(state.startMillis, first)
        when {
            before == null -> Unit // nothing counted yet: start from the opening sum
            before.balanceAfter != null -> opening = before.balanceAfter
            else -> first = Long.MIN_VALUE
        }
    }
    val changes = balanceChanges(dao.rowsFrom(first), state.startMillis, opening)
    if (changes.isNotEmpty()) dao.updateBalances(changes)
    if (!known) dao.setBalanceState(state)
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

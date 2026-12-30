package app.balancetracker.data

import app.balancetracker.data.db.LoanKind
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import app.balancetracker.data.db.TxnBalance
import app.balancetracker.data.db.transferTxn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TransactionBalancesTest {
    private val rows = listOf(
        Txn(5, 100, TxType.INCOME, 9, null),
        Txn(1, 50, TxType.EXPENSE, 10, null),
        Txn(2, 10, TxType.EXPENSE, 10, null, loan = LoanKind.LEND),
        transferTxn(3, 500, 10, 1, 2, null),
        Txn(4, 200, TxType.INCOME, 11, null, excluded = true),
        Txn(6, 30, TxType.INCOME, 12, null, accountId = 2),
    )

    @Test
    fun backfill_includes_loans_and_carries_total_across_transfers_and_exclusions() {
        val changes = balanceChanges(rows, start = 10, opening = 50)
        assertEquals(
            listOf(TxnBalance(1, 0), TxnBalance(2, -10), TxnBalance(3, -10), TxnBalance(4, -10), TxnBalance(6, 20)),
            changes,
        )
        val filled = rows.map { row -> row.copy(balanceAfter = changes.find { it.id == row.id }?.balanceAfter) }
        assertTrue(balanceChanges(filled, start = 10, opening = 50).isEmpty())
        assertEquals(listOf(TxnBalance(6, 20)), balanceChanges(filled.dropLast(1) + rows.last(), 10, 50))
    }

    @Test
    fun moving_start_clears_untracked_rows_and_recalculates_later_ones() {
        val old = rows.map { it.copy(balanceAfter = 999) }
        assertEquals(listOf(null, null, null, null, 50L, 80L), balanceChanges(old, 11, 50).map { it.balanceAfter })
        assertEquals(old.map { TxnBalance(it.id, null) }, balanceChanges(old, 10, null))
    }
}

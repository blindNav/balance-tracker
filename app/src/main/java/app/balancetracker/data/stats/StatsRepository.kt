package app.balancetracker.data.stats

import androidx.room.withTransaction
import app.balancetracker.data.db.AppDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Reads one period for [BalanceCalculator]: an SQL sum for its opening balance plus its own rows. */
class StatsRepository(private val db: AppDatabase) {

    /**
     * Both reads from one snapshot, so an edit that moves a transaction across the period's start
     * never shows a half-updated balance.
     */
    suspend fun load(r: StatsRange): PeriodData = db.withTransaction {
        val dao = db.txnDao()
        PeriodData(dao.netBetween(r.startMillis, r.fromMillis), dao.getBetween(r.fromMillis, r.toMillis))
    }

    /** Emits now and after each change to the transactions table; an unchanged result is not repeated. */
    fun observe(r: StatsRange): Flow<PeriodData> =
        db.invalidationTracker.createFlow("transactions", emitInitialState = true)
            .conflate()
            .map { load(r) }
            .distinctUntilChanged()
}

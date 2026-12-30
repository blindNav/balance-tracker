package app.balancetracker.data

import androidx.room.withTransaction
import app.balancetracker.data.db.AppDatabase
import app.balancetracker.data.db.BankLoan
import app.balancetracker.data.db.BankLoanPart
import app.balancetracker.data.db.BankLoanRate
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.LoanKind
import app.balancetracker.data.db.MAIN_ACCOUNT_ID
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** How the borrowed money arrived, which decides whether adding the loan changes the balance. */
enum class LoanReceived {
    /** Paid into one of your accounts: an "I borrowed" entry on the start date (balance up, not income). */
    INTO_ACCOUNT,

    /** Paid straight to a seller (house, car): only the debt is tracked, the balance does not change. */
    TO_SELLER,

    /** Taken before using the app: tracked from what is still owed today; the balance does not change. */
    ALREADY_HAD,
}

/**
 * Adds, edits and closes bank loans and records their payments. A payment is up to three rows
 * saved together: principal ("I paid back": balance down, not spending), interest and a fee
 * (spending in the loan's category).
 */
class BankLoansRepository(private val db: AppDatabase, private val transactions: TransactionsRepository) {
    private val dao = db.bankLoanDao()
    private val txnDao = db.txnDao()

    sealed interface SaveResult {
        data class Saved(val id: Long) : SaveResult
        data class NameTaken(val name: String) : SaveResult
    }

    /**
     * Adds ([loan] id 0) or updates a loan with its [rates] (from-day → basis points; the first one
     * applies from the start date). [newCategoryName] set = interest goes to an expense category of
     * that name, added if missing. The money-received entry follows [received]. An account deleted
     * meanwhile is replaced with the main one.
     */
    suspend fun save(
        loan: BankLoan,
        rates: List<Pair<Long, Int>>,
        received: LoanReceived,
        newCategoryName: String? = null,
        zone: ZoneId = ZoneId.systemDefault(),
    ): SaveResult = db.withTransaction {
        val name = loan.name.trim()
        if (dao.countSameName(name, loan.id) > 0) return@withTransaction SaveResult.NameTaken(name)
        val categoryId = newCategoryName?.trim()?.takeIf { it.isNotEmpty() }?.let { ensureExpenseCategory(it) } ?: loan.categoryId
        val clean = loan.copy(
            name = name,
            lender = loan.lender.trim(),
            note = loan.note?.trim()?.ifEmpty { null },
            categoryId = categoryId,
            accountId = if (db.accountDao().exists(loan.accountId)) loan.accountId else MAIN_ACCOUNT_ID,
            openingPrincipal = if (received == LoanReceived.ALREADY_HAD) loan.openingPrincipal ?: loan.principal else null,
            openingEpochDay = if (received == LoanReceived.ALREADY_HAD) loan.openingEpochDay ?: LocalDate.now().toEpochDay() else null,
        )
        val id = if (clean.id == 0L) dao.insert(clean) else clean.id.also { dao.update(clean) }

        dao.deleteRatesOf(id)
        val sorted = rates.sortedBy { it.first }.ifEmpty { listOf(clean.startEpochDay to 0) }
        dao.insertRates(
            sorted.mapIndexed { i, (from, bp) ->
                // the first rate applies from the start date, whatever day it was given
                BankLoanRate(loanId = id, fromEpochDay = if (i == 0) clean.startEpochDay else from, annualRateBp = bp)
            },
        )

        val disbursement = txnDao.bankLoanRows(id).firstOrNull { it.loanPart == BankLoanPart.DISBURSEMENT }
        if (received == LoanReceived.INTO_ACCOUNT) {
            val time = disbursement?.let { java.time.Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalTime() } ?: LocalTime.NOON
            val row = Txn(
                id = disbursement?.id ?: 0,
                amount = clean.principal,
                type = LoanKind.BORROW.type,
                timestamp = LocalDateTime.of(LocalDate.ofEpochDay(clean.startEpochDay), time).atZone(zone).toInstant().toEpochMilli(),
                categoryId = null,
                note = disbursement?.note,
                loan = LoanKind.BORROW,
                accountId = clean.accountId,
                bankLoanId = id,
                loanPart = BankLoanPart.DISBURSEMENT,
            )
            transactions.save(row)
        } else if (disbursement != null) {
            transactions.delete(disbursement)
        }
        SaveResult.Saved(id)
    }

    /** Id of the expense category named [name] (any case), added at the end of the list when missing. */
    private suspend fun ensureExpenseCategory(name: String): Long {
        val cats = db.categoryDao()
        cats.getAll().firstOrNull { it.type == TxType.EXPENSE && it.name.equals(name, ignoreCase = true) }?.let { return it.id }
        return cats.insert(
            Category(name = name, type = TxType.EXPENSE, color = INTEREST_COLOR, sortOrder = cats.maxSortOrder(TxType.EXPENSE) + 1),
        )
    }

    /**
     * Records (or replaces) the payment of installment [no]: the rows of amounts above 0, at
     * [timestamp] from [accountId]. The [note] goes on the first row. false = nothing saved, the account
     * no longer exists. A loan whose own account is gone takes [accountId] for its next payments.
     */
    suspend fun recordPayment(
        loan: BankLoan,
        no: Int,
        timestamp: Long,
        accountId: Long,
        principal: Long,
        interest: Long,
        fee: Long,
        note: String?,
    ): Boolean = db.withTransaction {
        if (!db.accountDao().exists(accountId)) return@withTransaction false
        dao.byId(loan.id)?.let { if (!db.accountDao().exists(it.accountId)) dao.update(it.copy(accountId = accountId)) }
        val parts = listOf(BankLoanPart.PRINCIPAL to principal, BankLoanPart.INTEREST to interest, BankLoanPart.FEE to fee)
            .filter { it.second > 0 }
        val cleanNote = note?.trim()?.ifEmpty { null }
        transactions.replaceLoanRows(
            loan.id, no,
            parts.mapIndexed { i, (part, amount) ->
                Txn(
                    amount = amount,
                    type = TxType.EXPENSE,
                    timestamp = timestamp,
                    categoryId = if (part == BankLoanPart.PRINCIPAL) null else loan.categoryId,
                    note = if (i == 0) cleanNote else null,
                    loan = if (part == BankLoanPart.PRINCIPAL) LoanKind.DEBT_REPAID else null,
                    accountId = accountId,
                    bankLoanId = loan.id,
                    loanPart = part,
                    installmentNo = no,
                )
            },
        )
        true
    }

    /** The rows recorded for installment [no] (empty = not paid yet). */
    suspend fun paymentRows(loanId: Long, no: Int): List<Txn> = txnDao.bankLoanRows(loanId).filter { it.installmentNo == no }

    suspend fun deletePayment(loanId: Long, no: Int) = transactions.replaceLoanRows(loanId, no)

    suspend fun setClosed(loan: BankLoan, closed: Boolean) = dao.update(loan.copy(closed = closed))

    /** Rows of the loan (payments and money received): what deleting it also deletes. */
    suspend fun rowCount(loanId: Long): Int = txnDao.bankLoanRows(loanId).size

    /** Deletes the loan, its rates and every row of it. */
    suspend fun delete(loan: BankLoan) = db.withTransaction {
        transactions.replaceLoanRows(loan.id, installment = null)
        dao.deleteRatesOf(loan.id)
        dao.delete(loan)
    }

    suspend fun byId(id: Long): BankLoan? = dao.byId(id)

    suspend fun ratesOf(id: Long): List<BankLoanRate> = dao.ratesOf(id)

    companion object {
        /** Brown, for the interest category the app adds. */
        const val INTEREST_COLOR = 0xFF6D4C41
    }
}

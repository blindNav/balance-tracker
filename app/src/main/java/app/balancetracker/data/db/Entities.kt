package app.balancetracker.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class TxType { INCOME, EXPENSE }

/** The account every entry from before accounts existed (app 0.7.0 and older) belongs to; it cannot be deleted. */
const val MAIN_ACCOUNT_ID = 1L

/**
 * A bank account, wallet, cash… Every transaction belongs to one. The total balance is the sum of
 * all accounts. The main account ([MAIN_ACCOUNT_ID]) has the initial balance from the settings;
 * other accounts have their own [initialBalance].
 */
@Entity(
    tableName = "accounts",
    indices = [Index(value = ["name"], unique = true)],
)
data class Account(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Blank for the main account until it is renamed (shown as "Main account" in the app language). */
    val name: String,
    /** Balance on the start date (before any entry); always 0 for the main account, which uses the settings' initial balance. */
    val initialBalance: Long = 0,
    val sortOrder: Int = 0,
    /** Hidden from pickers, history kept. The main account is never archived. */
    val archived: Boolean = false,
) {
    val isMain: Boolean get() = id == MAIN_ACCOUNT_ID
}

/** Accounts to offer in a picker: the active ones, plus [keepIds] (the entry's own accounts) even when archived. */
@JvmName("selectableAccounts")
fun List<Account>.selectable(vararg keepIds: Long?): List<Account> = filter { !it.archived || it.id in keepIds }

/**
 * A lent / debt entry. It moves the balance (in the direction of [type]) but is not income or
 * spending: it changes what a person owes you ([LEND], [LENT_REPAID]) or what you owe them
 * ([BORROW], [DEBT_REPAID]).
 */
enum class LoanKind(val type: TxType) {
    /** You lend money: balance down, lent up. */
    LEND(TxType.EXPENSE),

    /** They pay back what you lent: balance up, lent down. */
    LENT_REPAID(TxType.INCOME),

    /** You borrow money: balance up, debt up. */
    BORROW(TxType.INCOME),

    /** You pay back what you borrowed: balance down, debt down. */
    DEBT_REPAID(TxType.EXPENSE),
    ;

    /** true = changes the lent total, false = changes the debt total. */
    val isLent: Boolean get() = this == LEND || this == LENT_REPAID
}

/** Someone you lend money to or borrow from. */
@Entity(
    tableName = "people",
    indices = [Index(value = ["name"], unique = true)],
)
data class Person(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** What they already owed you before you started tracking; does not change the balance. */
    val initialLent: Long = 0,
    /** What you already owed them before you started tracking; does not change the balance. */
    val initialDebt: Long = 0,
    /** Hidden from pickers, history kept. */
    val archived: Boolean = false,
)

/** People to offer in a picker: the active ones, plus [keepId] (the entry's own person) even when archived. */
@JvmName("selectablePeople")
fun List<Person>.selectable(keepId: Long?): List<Person> = filter { !it.archived || it.id == keepId }

@Entity(
    tableName = "categories",
    indices = [Index(value = ["name", "type"], unique = true)],
)
data class Category(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: TxType,
    /** ARGB color, e.g. 0xFF43A047. */
    val color: Long,
    val sortOrder: Int,
    /** Hidden from pickers, history kept. */
    val archived: Boolean = false,
    /** Spending limit per month (expense categories); null = no budget. */
    val monthlyBudget: Long? = null,
)

/**
 * Categories to offer in a picker: the active ones, plus [keepId] (the category the entry already
 * has) even when that one is archived.
 */
fun List<Category>.selectable(keepId: Long?): List<Category> = filter { !it.archived || it.id == keepId }

@Entity(
    tableName = "transactions",
    indices = [
        Index("timestamp"), Index("categoryId"), Index("personId"), Index("accountId"), Index("toAccountId"), Index("bankLoanId"),
    ],
    foreignKeys = [
        ForeignKey(
            entity = Category::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = Person::class,
            parentColumns = ["id"],
            childColumns = ["personId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
)
data class Txn(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Always positive, in VND (no decimals). */
    val amount: Long,
    val type: TxType,
    /** Epoch millis. */
    val timestamp: Long,
    /** null for a lent / debt entry, or if the category was deleted later. */
    val categoryId: Long?,
    val note: String? = null,
    /**
     * Left out of all totals and of every account's balance: an old "own transfer — not counted"
     * entry, or (with [toAccountId] set) a transfer, which moves money between two accounts only.
     */
    val excluded: Boolean = false,
    /** Set for a lent / debt entry: counted in the balance, not in income or spending. [type] is always [LoanKind.type]. */
    val loan: LoanKind? = null,
    /** The person of a lent / debt entry; null for other entries (or if the person was deleted). */
    val personId: Long? = null,
    /** The account the money comes from or goes to (for a transfer: the one it leaves). */
    @ColumnInfo(defaultValue = "1") val accountId: Long = MAIN_ACCOUNT_ID,
    /** Set for a transfer: the account the money goes to. A transfer is [excluded] and has no category, loan or person. */
    val toAccountId: Long? = null,
    /** The bank loan this row belongs to (money received, principal, interest or a fee); null for other rows. */
    val bankLoanId: Long? = null,
    /** Which part of the bank loan this row is; set together with [bankLoanId]. */
    val loanPart: BankLoanPart? = null,
    /** The installment of the loan's schedule this row pays (1 = first); null for money received. */
    val installmentNo: Int? = null,
    /** Total across all accounts after this row in timestamp/id order. Null outside the tracked period. */
    val balanceAfter: Long? = null,
) {
    val isTransfer: Boolean get() = toAccountId != null
}

/**
 * What every stored [Txn.balanceAfter] was worked out from (one row). While it matches the settings and
 * accounts, a change only needs the rows after it. Derived data: not in the backup file.
 */
@Entity(tableName = "balance_state")
data class BalanceState(
    @PrimaryKey val id: Int = 1,
    /** Starting balance of all accounts; null = not set up yet. */
    val opening: Long?,
    /** Start of the tracking date in the phone's time zone. */
    val startMillis: Long,
)

/** Income as +amount, spending as -amount. */
val Txn.signedAmount: Long get() = if (type == TxType.INCOME) amount else -amount

/**
 * A transfer of [amount] from [fromAccountId] to [toAccountId]. It changes the two accounts' balances
 * only: not the total balance, income or spending ([Txn.excluded]).
 */
fun transferTxn(id: Long = 0, amount: Long, timestamp: Long, fromAccountId: Long, toAccountId: Long, note: String?): Txn =
    Txn(
        id = id,
        amount = amount,
        type = TxType.EXPENSE,
        timestamp = timestamp,
        categoryId = null,
        note = note,
        excluded = true,
        accountId = fromAccountId,
        toAccountId = toAccountId,
    )

/**
 * A transaction that repeats every month (salary, rent, subscriptions).
 * Months are stored as [monthIndex] = year * 12 + (month - 1).
 */
@Entity(
    tableName = "recurring",
    indices = [Index("categoryId")],
    foreignKeys = [
        ForeignKey(
            entity = Category::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
)
data class Recurring(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amount: Long,
    val type: TxType,
    val categoryId: Long?,
    val note: String? = null,
    /** 1–31; months with fewer days use their last day. */
    val dayOfMonth: Int,
    /** First month to add. */
    val startMonth: Int,
    /** Last month already added; null = none yet. */
    val lastAddedMonth: Int? = null,
    val active: Boolean = true,
    /** The account the added transactions belong to. */
    @ColumnInfo(defaultValue = "1") val accountId: Long = MAIN_ACCOUNT_ID,
)

/**
 * How the lender works out each installment (see LoanSchedule). Interest is a yearly rate.
 */
enum class RepaymentMethod {
    /** Dư nợ giảm dần, gốc đều: the same principal every month, interest on what is still owed (payments go down). */
    EQUAL_PRINCIPAL,

    /** Trả góp đều: the same payment every month; the interest part shrinks and the principal part grows. */
    ANNUITY,

    /** Lãi phẳng: interest on the amount borrowed every month, however much is repaid (finance companies). */
    FLAT,

    /** Interest every month, all the principal in the last installment. */
    INTEREST_ONLY,
}

/** How interest for one month is counted. */
enum class DayCount {
    /** Days actually in the period × yearly rate / 365 (Vietnamese banks, Circular 14/2017). */
    ACTUAL_365,

    /** Yearly rate / 12 every month. */
    MONTHLY,
}

/** Which part of a bank loan a transaction is. */
enum class BankLoanPart {
    /** The money paid out into an account ("I borrowed": balance up, not income). */
    DISBURSEMENT,

    /** Principal repaid ("I paid back": balance down, not spending). */
    PRINCIPAL,

    /** Interest: spending, in the loan's category. */
    INTEREST,

    /** A fee or penalty: spending, in the loan's category. */
    FEE,
}

/**
 * Money borrowed from a bank or finance company, repaid in monthly installments. The schedule is
 * worked out from these terms, the [BankLoanRate]s and the rows recorded so far (never stored).
 * Its rows are transactions with [Txn.bankLoanId]: principal moves the balance like a lent / debt
 * entry, interest and fees are spending in [categoryId].
 */
@Entity(
    tableName = "bank_loans",
    indices = [Index(value = ["name"], unique = true), Index("categoryId")],
    foreignKeys = [
        ForeignKey(
            entity = Category::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
)
data class BankLoan(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Bank or finance company; may be blank. */
    val lender: String = "",
    /** Amount borrowed (VND). */
    val principal: Long,
    /** The day the money was paid out; interest of the first installment runs from it. */
    val startEpochDay: Long,
    /** Number of monthly installments. */
    val termMonths: Int,
    val method: RepaymentMethod,
    val dayCount: DayCount = DayCount.ACTUAL_365,
    /** Due date of installment 1; the next ones fall on the same day of each month (or the month's last day). */
    val firstDueEpochDay: Long,
    /**
     * For a loan taken before it was added to the app: principal still owed on [openingEpochDay].
     * Installments due before that day count as paid before tracking. null = tracked from the start.
     */
    val openingPrincipal: Long? = null,
    val openingEpochDay: Long? = null,
    /** The account payments are made from (and the money went into). */
    @ColumnInfo(defaultValue = "1") val accountId: Long = MAIN_ACCOUNT_ID,
    /** Spending category of interest and fees; null = none (or it was deleted). */
    val categoryId: Long? = null,
    /** Repaid or moved elsewhere: kept for history, left off Home. */
    val closed: Boolean = false,
    val note: String? = null,
)

/**
 * The yearly rate from [fromEpochDay] on, until the loan's next rate (a fixed or promotional rate,
 * then a floating one). [annualRateBp] is in basis points: 10.5 % = 1050.
 */
@Entity(
    tableName = "bank_loan_rates",
    indices = [Index("loanId")],
    foreignKeys = [
        ForeignKey(
            entity = BankLoan::class,
            parentColumns = ["id"],
            childColumns = ["loanId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class BankLoanRate(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val loanId: Long,
    val fromEpochDay: Long,
    val annualRateBp: Int,
)

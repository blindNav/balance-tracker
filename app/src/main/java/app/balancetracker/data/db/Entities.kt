package app.balancetracker.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class TxType { INCOME, EXPENSE }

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
    indices = [Index("timestamp"), Index("categoryId"), Index("personId")],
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
    /** Transfer between own accounts — left out of all totals. */
    val excluded: Boolean = false,
    /** Set for a lent / debt entry: counted in the balance, not in income or spending. [type] is always [LoanKind.type]. */
    val loan: LoanKind? = null,
    /** The person of a lent / debt entry; null for other entries (or if the person was deleted). */
    val personId: Long? = null,
)

/** Income as +amount, spending as -amount. */
val Txn.signedAmount: Long get() = if (type == TxType.INCOME) amount else -amount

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
)

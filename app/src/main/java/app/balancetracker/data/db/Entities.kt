package app.balancetracker.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class TxType { INCOME, EXPENSE }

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
    indices = [Index("timestamp"), Index("categoryId")],
    foreignKeys = [
        ForeignKey(
            entity = Category::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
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
    /** null only if the category was deleted later. */
    val categoryId: Long?,
    val note: String? = null,
    /** Transfer between own accounts — left out of all totals. */
    val excluded: Boolean = false,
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

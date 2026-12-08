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
)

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

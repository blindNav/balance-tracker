package app.balancetracker.data

import app.balancetracker.data.db.Category
import app.balancetracker.data.db.TxType

/** Same categories as Personal_Balance_Tracker.xlsx (month sheets, columns B..T). */
object SeedCategories {

    /** Colors offered when adding / editing a category. */
    val palette: List<Long> = listOf(
        0xFFE53935, 0xFF1E88E5, 0xFFFDD835, 0xFFFB8C00, 0xFF6D4C41, 0xFF3949AB,
        0xFF8E24AA, 0xFF00897B, 0xFFD81B60, 0xFF5E35B1, 0xFF43A047, 0xFF00ACC1,
        0xFFF4511E, 0xFFC0CA33, 0xFFEC407A, 0xFF757575, 0xFF546E7A, 0xFF7CB342,
        0xFF2E7D32, 0xFF1B5E20,
    )

    private val expense = listOf(
        "Food", "Transportation", "Utility", "Junk food", "Debt pay", "Gundam", "CD", "Goods",
        "Manga / LN / Artbook", "Rent / housing", "Healthcare", "Subscriptions", "Entertainment",
        "Clothing", "Gifts", "Other", "Gas", "hang out",
    )

    private val income = listOf("Monthly income", "Extra money")

    val all: List<Category> =
        income.mapIndexed { i, name ->
            Category(name = name, type = TxType.INCOME, color = 0xFF2E7D32 - i * 0x1000, sortOrder = i)
        } + expense.mapIndexed { i, name ->
            Category(name = name, type = TxType.EXPENSE, color = palette[i % palette.size], sortOrder = i)
        }
}

package app.balancetracker.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Schema history (keep every step so updates never lose data):
 * - v1 (app 0.1.0): transactions with notification fields + raw_notifications + category_rules.
 * - v1 (app 0.2.0): same version number, manual-entry schema (notification fields removed).
 * - v2 (app 0.3.0): manual-entry schema. [MIGRATION_1_2] accepts either kind of v1.
 * - v3 (app 0.5.0): category budgets + repeating transactions ([MIGRATION_2_3]).
 *
 * Never use fallbackToDestructiveMigration: it would wipe the user's data on update.
 */
@Database(
    entities = [Category::class, Txn::class, Recurring::class],
    version = 3,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun categoryDao(): CategoryDao
    abstract fun txnDao(): TxnDao
    abstract fun recurringDao(): RecurringDao

    companion object {
        const val NAME = "balance.db"

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
    }
}

/** Both 0.1.0 and 0.2.0 wrote "version 1" with different tables; bring either to v2. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        val columns = db.query("PRAGMA table_info(`transactions`)").use { c ->
            val nameIdx = c.getColumnIndexOrThrow("name")
            buildSet { while (c.moveToNext()) add(c.getString(nameIdx)) }
        }
        if ("dedupeKey" in columns || "source" in columns) {
            // 0.1.0 schema: rebuild transactions without the notification columns, keep every row.
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `transactions_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`amount` INTEGER NOT NULL, `type` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, " +
                    "`categoryId` INTEGER, `note` TEXT, `excluded` INTEGER NOT NULL, " +
                    "FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
            )
            db.execSQL(
                "INSERT INTO `transactions_new` (`id`, `amount`, `type`, `timestamp`, `categoryId`, `note`, `excluded`) " +
                    "SELECT `id`, `amount`, `type`, `timestamp`, `categoryId`, `note`, `excluded` FROM `transactions`",
            )
            db.execSQL("DROP TABLE `transactions`")
            db.execSQL("ALTER TABLE `transactions_new` RENAME TO `transactions`")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_timestamp` ON `transactions` (`timestamp`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_categoryId` ON `transactions` (`categoryId`)")
        }
        db.execSQL("DROP TABLE IF EXISTS `raw_notifications`")
        db.execSQL("DROP TABLE IF EXISTS `category_rules`")
    }
}

/** 0.5.0: monthly budget per category, repeating transactions. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `categories` ADD COLUMN `monthlyBudget` INTEGER")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `recurring` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`amount` INTEGER NOT NULL, `type` TEXT NOT NULL, `categoryId` INTEGER, `note` TEXT, " +
                "`dayOfMonth` INTEGER NOT NULL, `startMonth` INTEGER NOT NULL, `lastAddedMonth` INTEGER, " +
                "`active` INTEGER NOT NULL, " +
                "FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_recurring_categoryId` ON `recurring` (`categoryId`)")
    }
}

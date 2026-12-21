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
 * - v4 (app 0.6.0): people + lent / debt entries ([MIGRATION_3_4]).
 * - v5 (app 0.8.0): accounts, transfers between them ([MIGRATION_4_5]). Every older row belongs to the main account.
 *
 * Never use fallbackToDestructiveMigration: it would wipe the user's data on update.
 */
@Database(
    entities = [Category::class, Txn::class, Recurring::class, Person::class, Account::class],
    version = 5,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun categoryDao(): CategoryDao
    abstract fun txnDao(): TxnDao
    abstract fun recurringDao(): RecurringDao
    abstract fun personDao(): PersonDao
    abstract fun accountDao(): AccountDao

    companion object {
        const val NAME = "balance.db"

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                .addMigrations(*ALL_MIGRATIONS)
                .addCallback(CreateMainAccount)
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

/** 0.6.0: people, and lent / debt entries in transactions (loan kind + person). */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `people` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                "`initialLent` INTEGER NOT NULL, `initialDebt` INTEGER NOT NULL, `archived` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_people_name` ON `people` (`name`)")
        // A new foreign key: rebuild transactions (Room's way to change constraints), keeping every row and id.
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `transactions_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`amount` INTEGER NOT NULL, `type` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, `categoryId` INTEGER, " +
                "`note` TEXT, `excluded` INTEGER NOT NULL, `loan` TEXT, `personId` INTEGER, " +
                "FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL , " +
                "FOREIGN KEY(`personId`) REFERENCES `people`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
        )
        db.execSQL(
            "INSERT INTO `transactions_new` (`id`, `amount`, `type`, `timestamp`, `categoryId`, `note`, `excluded`) " +
                "SELECT `id`, `amount`, `type`, `timestamp`, `categoryId`, `note`, `excluded` FROM `transactions`",
        )
        db.execSQL("DROP TABLE `transactions`")
        db.execSQL("ALTER TABLE `transactions_new` RENAME TO `transactions`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_timestamp` ON `transactions` (`timestamp`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_categoryId` ON `transactions` (`categoryId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_personId` ON `transactions` (`personId`)")
    }
}

/** The main account; a blank name is shown as "Main account" in the app language. */
private const val INSERT_MAIN_ACCOUNT =
    "INSERT OR IGNORE INTO `accounts` (`id`, `name`, `initialBalance`, `sortOrder`, `archived`) VALUES ($MAIN_ACCOUNT_ID, '', 0, 0, 0)"

/** A new database starts with the main account, which every entry belongs to by default. */
object CreateMainAccount : RoomDatabase.Callback() {
    override fun onCreate(db: SupportSQLiteDatabase) = db.execSQL(INSERT_MAIN_ACCOUNT)
}

/**
 * 0.8.0: accounts. The main account takes every existing transaction and repeating entry (its
 * starting balance stays the settings' initial balance); transfers name the account they go to.
 */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `accounts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                "`initialBalance` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL, `archived` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_accounts_name` ON `accounts` (`name`)")
        db.execSQL(INSERT_MAIN_ACCOUNT)
        db.execSQL("ALTER TABLE `transactions` ADD COLUMN `accountId` INTEGER NOT NULL DEFAULT 1")
        db.execSQL("ALTER TABLE `transactions` ADD COLUMN `toAccountId` INTEGER")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_accountId` ON `transactions` (`accountId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_toAccountId` ON `transactions` (`toAccountId`)")
        db.execSQL("ALTER TABLE `recurring` ADD COLUMN `accountId` INTEGER NOT NULL DEFAULT 1")
    }
}

/** Every migration, oldest first (the app and MigrationTest use the same list). */
val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)

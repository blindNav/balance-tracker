package app.balancetracker.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.balancetracker.data.db.ALL_MIGRATIONS
import app.balancetracker.data.db.AppDatabase
import app.balancetracker.data.db.MIGRATION_2_3
import app.balancetracker.data.db.MIGRATION_3_4
import app.balancetracker.data.db.MIGRATION_4_5
import app.balancetracker.data.db.MAIN_ACCOUNT_ID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Updates keep data: every shipped schema migrates to the current one and Room accepts the result. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val name = "migration-test.db"
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule
    val helper = MigrationTestHelper(instrumentation, AppDatabase::class.java)

    private fun insertSample(version: Int, more: (androidx.sqlite.db.SupportSQLiteDatabase) -> Unit = {}) {
        helper.createDatabase(name, version).use { db ->
            db.execSQL("INSERT INTO categories (id, name, type, color, sortOrder, archived) VALUES (3, 'Food', 'EXPENSE', 4293212469, 0, 0)")
            db.execSQL("INSERT INTO transactions (id, amount, type, timestamp, categoryId, note, excluded) VALUES (1, 45000, 'EXPENSE', 1765000000000, 3, 'pho', 0)")
            more(db)
        }
    }

    private fun checkWithRoom(recurring: Int = 0) = runBlocking {
        val db = Room.databaseBuilder(instrumentation.targetContext, AppDatabase::class.java, name)
            .addMigrations(*ALL_MIGRATIONS)
            .build()
        try {
            val txns = db.txnDao().getAll()
            assertEquals(listOf(45000L), txns.map { it.amount })
            assertEquals("pho", txns.single().note)
            assertEquals(1L, txns.single().id)
            assertNull(txns.single().loan)
            assertNull(txns.single().personId)
            assertEquals(3L, txns.single().categoryId)
            assertNull(db.categoryDao().getAll().single { it.id == 3L }.monthlyBudget)
            assertEquals(recurring, db.recurringDao().getAll().size)
            assertEquals(0, db.personDao().getAll().size)
            // every older row belongs to the main account, which the update adds
            assertEquals(MAIN_ACCOUNT_ID, txns.single().accountId)
            assertNull(txns.single().toAccountId)
            assertEquals(listOf(MAIN_ACCOUNT_ID to ""), db.accountDao().getAll().map { it.id to it.name })
        } finally {
            db.close()
        }
    }

    @Test
    fun v1_to_current() {
        insertSample(1)
        helper.runMigrationsAndValidate(name, CURRENT, true, *ALL_MIGRATIONS).close()
        checkWithRoom()
    }

    @Test
    fun v2_to_current() {
        insertSample(2)
        helper.runMigrationsAndValidate(name, CURRENT, true, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5).close()
        checkWithRoom()
    }

    @Test
    fun v3_to_current() {
        insertSample(3)
        helper.runMigrationsAndValidate(name, CURRENT, true, MIGRATION_3_4, MIGRATION_4_5).close()
        checkWithRoom()
    }

    @Test
    fun v4_to_current_keeps_repeating_entries_in_the_main_account() {
        insertSample(4) { db ->
            db.execSQL("INSERT INTO recurring (id, amount, type, categoryId, dayOfMonth, startMonth, active) VALUES (2, 99000, 'EXPENSE', 3, 5, 24312, 1)")
        }
        helper.runMigrationsAndValidate(name, CURRENT, true, MIGRATION_4_5).close()
        checkWithRoom(recurring = 1)
        runBlocking {
            val db = Room.databaseBuilder(instrumentation.targetContext, AppDatabase::class.java, name).addMigrations(*ALL_MIGRATIONS).build()
            try {
                assertEquals(listOf(MAIN_ACCOUNT_ID), db.recurringDao().getAll().map { it.accountId })
            } finally {
                db.close()
            }
        }
    }

    private companion object {
        const val CURRENT = 5
    }
}

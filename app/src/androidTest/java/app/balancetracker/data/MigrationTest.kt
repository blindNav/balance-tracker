package app.balancetracker.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.balancetracker.data.db.AppDatabase
import app.balancetracker.data.db.MIGRATION_1_2
import app.balancetracker.data.db.MIGRATION_2_3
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

    private fun insertSample(version: Int) {
        helper.createDatabase(name, version).use { db ->
            db.execSQL("INSERT INTO categories (id, name, type, color, sortOrder, archived) VALUES (3, 'Food', 'EXPENSE', 4293212469, 0, 0)")
            db.execSQL("INSERT INTO transactions (id, amount, type, timestamp, categoryId, note, excluded) VALUES (1, 45000, 'EXPENSE', 1765000000000, 3, 'pho', 0)")
        }
    }

    private fun checkWithRoom() = runBlocking {
        val db = Room.databaseBuilder(instrumentation.targetContext, AppDatabase::class.java, name)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
            .build()
        try {
            val txns = db.txnDao().getAll()
            assertEquals(listOf(45000L), txns.map { it.amount })
            assertEquals("pho", txns.single().note)
            assertNull(db.categoryDao().getAll().single { it.id == 3L }.monthlyBudget)
            assertEquals(0, db.recurringDao().getAll().size)
        } finally {
            db.close()
        }
    }

    @Test
    fun v1_to_current() {
        insertSample(1)
        helper.runMigrationsAndValidate(name, 3, true, MIGRATION_1_2, MIGRATION_2_3).close()
        checkWithRoom()
    }

    @Test
    fun v2_to_current() {
        insertSample(2)
        helper.runMigrationsAndValidate(name, 3, true, MIGRATION_2_3).close()
        checkWithRoom()
    }
}

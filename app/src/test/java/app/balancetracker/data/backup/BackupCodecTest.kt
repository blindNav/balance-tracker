package app.balancetracker.data.backup

import app.balancetracker.data.db.Category
import app.balancetracker.data.db.Recurring
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.json.JSONObject
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File

class BackupCodecTest {

    private val data = BackupData(
        exportedAt = 1_765_000_000_000,
        appVersion = "0.3.0",
        currency = "VND",
        initialBalance = 1_000_000,
        initialBalanceEpochDay = 20_000,
        categories = listOf(
            Category(1, "Monthly income", TxType.INCOME, 0xFF2E7D32, 0),
            Category(3, "Food", TxType.EXPENSE, 0xFFE53935, 0, archived = true, monthlyBudget = 3_000_000),
        ),
        transactions = listOf(
            Txn(5, 50_000, TxType.EXPENSE, 1_765_000_000_123, categoryId = 3, note = "Phở \"bò\"\nline 2"),
            Txn(9, 10_000_000, TxType.INCOME, 1_765_000_000_456, categoryId = 1, excluded = true),
            Txn(12, 1, TxType.EXPENSE, 1_765_000_000_789, categoryId = null),
        ),
        recurring = listOf(
            Recurring(2, 10_000_000, TxType.INCOME, categoryId = 1, note = "Salary", dayOfMonth = 5, startMonth = 24311, lastAddedMonth = 24312),
            Recurring(4, 99_000, TxType.EXPENSE, categoryId = 3, dayOfMonth = 31, startMonth = 24312, active = false),
        ),
    )

    @Test
    fun round_trip_keeps_everything() {
        assertEquals(data, BackupCodec.decode(BackupCodec.encode(data)))
    }

    /**
     * A table added to the database must also go into the backup file and be watched by auto backup.
     * Unit tests run with the module directory (app/) as working directory.
     */
    @Test
    fun tables_are_the_ones_in_the_newest_database_schema() {
        val newest = File("schemas/app.balancetracker.data.db.AppDatabase").listFiles { f -> f.extension == "json" }!!
            .maxBy { it.nameWithoutExtension.toInt() }
        val entities = JSONObject(newest.readText()).getJSONObject("database").getJSONArray("entities")
        val tables = (0 until entities.length()).map { entities.getJSONObject(it).getString("tableName") }
        assertEquals("schema ${newest.name}", tables.toSet(), BackupCodec.TABLES.toSet())
    }

    @Test
    fun null_initial_balance_round_trips() {
        val d = data.copy(initialBalance = null)
        assertNull(BackupCodec.decode(BackupCodec.encode(d)).initialBalance)
    }

    @Test
    fun trailing_bytes_after_the_json_are_ignored() {
        // a provider that cannot truncate may leave old bytes at the end of the file
        val text = BackupCodec.encode(data) + "\n}}} old junk"
        assertEquals(data, BackupCodec.decode(text))
    }

    @Test
    fun missing_category_becomes_no_category() {
        val d = data.copy(categories = data.categories.filter { it.id != 3L })
        val decoded = BackupCodec.decode(BackupCodec.encode(d))
        assertNull(decoded.transactions.first { it.id == 5L }.categoryId)
    }

    @Test
    fun reads_version_1_files_from_app_0_3_and_0_4() {
        // what 0.3 / 0.4 wrote: no budgets, no repeating transactions
        val o = org.json.JSONObject(BackupCodec.encode(data))
        o.put("version", 1)
        o.remove("recurring")
        val cats = o.getJSONArray("categories")
        for (i in 0 until cats.length()) cats.getJSONObject(i).remove("monthlyBudget")
        val v1 = o.toString()
        val d = BackupCodec.decode(v1)
        assertEquals(data.transactions, d.transactions)
        assertEquals(emptyList<Recurring>(), d.recurring)
        assertNull(d.categories.first { it.id == 3L }.monthlyBudget)
    }

    @Test
    fun rejects_other_files() {
        assertThrows(BackupFormatException::class.java) { BackupCodec.decode("""{"hello":1}""") }
        assertThrows(BackupFormatException::class.java) { BackupCodec.decode("not json") }
        val newer = BackupCodec.encode(data).replace("\"version\": 2", "\"version\": 99")
        assertThrows(BackupFormatException::class.java) { BackupCodec.decode(newer) }
    }

    /** A damaged repeating entry must not reach the planner, which would add a row for every month since its start. */
    @Test
    fun rejects_bad_repeating_entries() {
        fun withRecurring(r: Recurring) = BackupCodec.encode(data.copy(recurring = listOf(r)))
        val ok = data.recurring.first()
        assertEquals(listOf(ok), BackupCodec.decode(withRecurring(ok)).recurring)
        for (bad in listOf(ok.copy(amount = 0), ok.copy(amount = -5), ok.copy(startMonth = 0), ok.copy(startMonth = 99_999))) {
            assertThrows(BackupFormatException::class.java) { BackupCodec.decode(withRecurring(bad)) }
        }
    }
}

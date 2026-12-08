package app.balancetracker.data.backup

import app.balancetracker.data.db.Category
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupCodecTest {

    private val data = BackupData(
        exportedAt = 1_765_000_000_000,
        appVersion = "0.3.0",
        currency = "VND",
        initialBalance = 1_000_000,
        initialBalanceEpochDay = 20_000,
        categories = listOf(
            Category(1, "Monthly income", TxType.INCOME, 0xFF2E7D32, 0),
            Category(3, "Food", TxType.EXPENSE, 0xFFE53935, 0, archived = true),
        ),
        transactions = listOf(
            Txn(5, 50_000, TxType.EXPENSE, 1_765_000_000_123, categoryId = 3, note = "Phở \"bò\"\nline 2"),
            Txn(9, 10_000_000, TxType.INCOME, 1_765_000_000_456, categoryId = 1, excluded = true),
            Txn(12, 1, TxType.EXPENSE, 1_765_000_000_789, categoryId = null),
        ),
    )

    @Test
    fun round_trip_keeps_everything() {
        assertEquals(data, BackupCodec.decode(BackupCodec.encode(data)))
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
    fun rejects_other_files() {
        assertThrows(BackupFormatException::class.java) { BackupCodec.decode("""{"hello":1}""") }
        assertThrows(BackupFormatException::class.java) { BackupCodec.decode("not json") }
        val newer = BackupCodec.encode(data).replace("\"version\": 1", "\"version\": 99")
        assertThrows(BackupFormatException::class.java) { BackupCodec.decode(newer) }
    }
}

package app.balancetracker.data.backup

import app.balancetracker.data.db.Category
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Everything the app stores, as one file. */
data class BackupData(
    val exportedAt: Long,
    val appVersion: String,
    val currency: String,
    val initialBalance: Long?,
    val initialBalanceEpochDay: Long,
    val categories: List<Category>,
    val transactions: List<Txn>,
)

class BackupFormatException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** JSON format, version 1. Readable by people and by future app versions. */
object BackupCodec {
    const val FORMAT = "balance-tracker-backup"
    const val VERSION = 1

    fun encode(d: BackupData): String {
        val root = JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("exportedAt", d.exportedAt)
            .put("appVersion", d.appVersion)
            .put(
                "settings",
                JSONObject()
                    .put("currency", d.currency)
                    .put("initialBalance", d.initialBalance ?: JSONObject.NULL)
                    .put("initialBalanceEpochDay", d.initialBalanceEpochDay),
            )
            .put(
                "categories",
                JSONArray(
                    d.categories.map { c ->
                        JSONObject()
                            .put("id", c.id)
                            .put("name", c.name)
                            .put("type", c.type.name)
                            .put("color", c.color)
                            .put("sortOrder", c.sortOrder)
                            .put("archived", c.archived)
                    },
                ),
            )
            .put(
                "transactions",
                JSONArray(
                    d.transactions.map { t ->
                        JSONObject()
                            .put("id", t.id)
                            .put("amount", t.amount)
                            .put("type", t.type.name)
                            .put("timestamp", t.timestamp)
                            .put("categoryId", t.categoryId ?: JSONObject.NULL)
                            .put("note", t.note ?: JSONObject.NULL)
                            .put("excluded", t.excluded)
                    },
                ),
            )
        return root.toString(1)
    }

    fun decode(text: String): BackupData = try {
        val root = JSONObject(text)
        if (root.optString("format") != FORMAT) throw BackupFormatException("Not a Balance Tracker backup file")
        val version = root.getInt("version")
        if (version > VERSION) throw BackupFormatException("Backup is from a newer app version; update the app first")

        val s = root.getJSONObject("settings")
        val categories = root.getJSONArray("categories").objects().map { o ->
            Category(
                id = o.getLong("id"),
                name = o.getString("name"),
                type = TxType.valueOf(o.getString("type")),
                color = o.getLong("color"),
                sortOrder = o.getInt("sortOrder"),
                archived = o.optBoolean("archived", false),
            )
        }
        val categoryIds = categories.map { it.id }.toSet()
        val transactions = root.getJSONArray("transactions").objects().map { o ->
            val amount = o.getLong("amount")
            if (amount <= 0) throw BackupFormatException("Bad amount $amount in transaction ${o.optLong("id")}")
            Txn(
                id = o.getLong("id"),
                amount = amount,
                type = TxType.valueOf(o.getString("type")),
                timestamp = o.getLong("timestamp"),
                // keep the row even if its category is missing from the file
                categoryId = o.optLongOrNull("categoryId")?.takeIf { it in categoryIds },
                note = o.optStringOrNull("note"),
                excluded = o.optBoolean("excluded", false),
            )
        }
        BackupData(
            exportedAt = root.getLong("exportedAt"),
            appVersion = root.optString("appVersion"),
            currency = s.optString("currency", "VND"),
            initialBalance = s.optLongOrNull("initialBalance"),
            initialBalanceEpochDay = s.getLong("initialBalanceEpochDay"),
            categories = categories,
            transactions = transactions,
        )
    } catch (e: JSONException) {
        throw BackupFormatException("Backup file is damaged: ${e.message}", e)
    } catch (e: IllegalArgumentException) {
        throw BackupFormatException("Backup file has an unknown value: ${e.message}", e)
    }

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

    private fun JSONObject.optLongOrNull(key: String): Long? = if (isNull(key)) null else getLong(key)

    private fun JSONObject.optStringOrNull(key: String): String? = if (isNull(key)) null else getString(key)
}

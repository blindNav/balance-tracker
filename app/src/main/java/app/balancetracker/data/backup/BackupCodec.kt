package app.balancetracker.data.backup

import app.balancetracker.data.db.Account
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.LoanKind
import app.balancetracker.data.db.MAIN_ACCOUNT_ID
import app.balancetracker.data.db.Person
import app.balancetracker.data.db.Recurring
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import app.balancetracker.data.recurring.monthIndex
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.YearMonth

/** Everything the app stores, as one file. */
data class BackupData(
    val exportedAt: Long,
    val appVersion: String,
    val currency: String,
    val initialBalance: Long?,
    val initialBalanceEpochDay: Long,
    val categories: List<Category>,
    val transactions: List<Txn>,
    val recurring: List<Recurring> = emptyList(),
    val people: List<Person> = emptyList(),
    /** Empty in files from before accounts (version 3 and older): restore then adds the main account. */
    val accounts: List<Account> = emptyList(),
)

/** [message] is a technical detail (English); screens show [reason] in the app language. */
class BackupFormatException(val reason: Reason, message: String, cause: Throwable? = null) : Exception(message, cause) {
    enum class Reason { NOT_A_BACKUP, NEWER_VERSION, DAMAGED }
}

/**
 * JSON format. Readable by people and by future app versions.
 * v1 (app 0.3–0.4): settings, categories, transactions. v2 (app 0.5): + category budgets, repeating transactions.
 * v3 (app 0.6): + people, lent / debt entries (transaction "loan" + "personId").
 * v4 (app 0.8): + accounts, transaction / repeating "accountId", transfers ("toAccountId").
 */
object BackupCodec {
    const val FORMAT = "balance-tracker-backup"
    const val VERSION = 4

    /**
     * Every database table the file stores. Auto backup watches these for changes, so a new table
     * must be added here (BackupCodecTest compares this list with the Room schema).
     */
    val TABLES: List<String> = listOf("categories", "transactions", "recurring", "people", "accounts")

    /** Repeating entries may start from January 2000 to December 2100 (as [monthIndex] values). */
    private val RECURRING_START_MONTHS = YearMonth.of(2000, 1).monthIndex()..YearMonth.of(2100, 12).monthIndex()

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
                            .put("monthlyBudget", c.monthlyBudget ?: JSONObject.NULL)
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
                            .put("loan", t.loan?.name ?: JSONObject.NULL)
                            .put("personId", t.personId ?: JSONObject.NULL)
                            .put("accountId", t.accountId)
                            .put("toAccountId", t.toAccountId ?: JSONObject.NULL)
                    },
                ),
            )
            .put(
                "recurring",
                JSONArray(
                    d.recurring.map { r ->
                        JSONObject()
                            .put("id", r.id)
                            .put("amount", r.amount)
                            .put("type", r.type.name)
                            .put("categoryId", r.categoryId ?: JSONObject.NULL)
                            .put("note", r.note ?: JSONObject.NULL)
                            .put("dayOfMonth", r.dayOfMonth)
                            .put("startMonth", r.startMonth)
                            .put("lastAddedMonth", r.lastAddedMonth ?: JSONObject.NULL)
                            .put("active", r.active)
                            .put("accountId", r.accountId)
                    },
                ),
            )
            .put(
                "people",
                JSONArray(
                    d.people.map { p ->
                        JSONObject()
                            .put("id", p.id)
                            .put("name", p.name)
                            .put("initialLent", p.initialLent)
                            .put("initialDebt", p.initialDebt)
                            .put("archived", p.archived)
                    },
                ),
            )
            .put(
                "accounts",
                JSONArray(
                    d.accounts.map { a ->
                        JSONObject()
                            .put("id", a.id)
                            .put("name", a.name)
                            .put("initialBalance", a.initialBalance)
                            .put("sortOrder", a.sortOrder)
                            .put("archived", a.archived)
                    },
                ),
            )
        return root.toString(1)
    }

    fun decode(text: String): BackupData = try {
        val root = JSONObject(text)
        if (root.optString("format") != FORMAT) throw BackupFormatException(BackupFormatException.Reason.NOT_A_BACKUP, "Not a Balance Tracker backup file")
        val version = root.getInt("version")
        if (version > VERSION) throw BackupFormatException(BackupFormatException.Reason.NEWER_VERSION, "Backup is from a newer app version $version")

        val s = root.getJSONObject("settings")
        val categories = root.getJSONArray("categories").objects().map { o ->
            Category(
                id = o.getLong("id"),
                name = o.getString("name"),
                type = TxType.valueOf(o.getString("type")),
                color = o.getLong("color"),
                sortOrder = o.getInt("sortOrder"),
                archived = o.optBoolean("archived", false),
                monthlyBudget = if (o.has("monthlyBudget")) o.optLongOrNull("monthlyBudget") else null,
            )
        }
        val categoryIds = categories.map { it.id }.toSet()
        val people = root.optJSONArray("people")?.objects()?.map { o ->
            Person(
                id = o.getLong("id"),
                name = o.getString("name"),
                initialLent = o.optLong("initialLent", 0),
                initialDebt = o.optLong("initialDebt", 0),
                archived = o.optBoolean("archived", false),
            )
        } ?: emptyList()
        val personIds = people.map { it.id }.toSet()
        val accounts = root.optJSONArray("accounts")?.objects()?.map { o ->
            val id = o.getLong("id")
            val name = o.getString("name").trim()
            // only the main account goes by its default (blank) name
            if (name.isEmpty() && id != MAIN_ACCOUNT_ID) throw BackupFormatException(BackupFormatException.Reason.DAMAGED, "Blank name of account $id")
            Account(
                id = id,
                name = name,
                // the main account's starting balance is the settings' initial balance
                initialBalance = if (id == MAIN_ACCOUNT_ID) 0 else o.optLong("initialBalance", 0).coerceAtLeast(0),
                sortOrder = o.optInt("sortOrder", 0),
                archived = id != MAIN_ACCOUNT_ID && o.optBoolean("archived", false),
            )
        } ?: emptyList()
        // Entries of an account missing from the file (or of a file without accounts) go to the main account.
        val accountIds = accounts.map { it.id }.toSet()
        fun accountOf(o: JSONObject, key: String): Long? = o.optLongOrNull(key)?.let { if (it in accountIds) it else MAIN_ACCOUNT_ID }
        val transactions = root.getJSONArray("transactions").objects().map { o ->
            val id = o.optLong("id")
            val amount = o.getLong("amount")
            if (amount <= 0) throw BackupFormatException(BackupFormatException.Reason.DAMAGED, "Bad amount $amount in transaction $id")
            val type = TxType.valueOf(o.getString("type"))
            val loan = o.optStringOrNull("loan")?.let(LoanKind::valueOf)
            // the type is what moves the balance: a lent / debt entry with the other one is damaged
            if (loan != null && loan.type != type) throw BackupFormatException(BackupFormatException.Reason.DAMAGED, "Bad type $type for $loan in transaction $id")
            val toAccountId = accountOf(o, "toAccountId")
            // a transfer only moves money between accounts: never a lent / debt entry
            if (toAccountId != null && loan != null) throw BackupFormatException(BackupFormatException.Reason.DAMAGED, "Transfer with $loan in transaction $id")
            Txn(
                id = o.getLong("id"),
                amount = amount,
                type = type,
                timestamp = o.getLong("timestamp"),
                // keep the row even if its category is missing from the file
                categoryId = o.optLongOrNull("categoryId")?.takeIf { it in categoryIds },
                note = o.optStringOrNull("note"),
                excluded = o.optBoolean("excluded", false),
                loan = loan,
                // keep the entry even if its person is missing from the file
                personId = o.optLongOrNull("personId")?.takeIf { it in personIds },
                accountId = accountOf(o, "accountId") ?: MAIN_ACCOUNT_ID,
                toAccountId = toAccountId,
            ).let { t ->
                // a transfer is never counted in the totals and has no category
                if (toAccountId != null) t.copy(excluded = true, categoryId = null, personId = null) else t
            }
        }
        val recurring = root.optJSONArray("recurring")?.objects()?.map { o ->
            val id = o.optLong("id")
            val day = o.getInt("dayOfMonth")
            if (day !in 1..31) throw BackupFormatException(BackupFormatException.Reason.DAMAGED, "Bad day $day in repeating transaction $id")
            val amount = o.getLong("amount")
            if (amount <= 0) throw BackupFormatException(BackupFormatException.Reason.DAMAGED, "Bad amount $amount in repeating transaction $id")
            // A start month far in the past would add one transaction for every month since then.
            val startMonth = o.getInt("startMonth")
            if (startMonth !in RECURRING_START_MONTHS) throw BackupFormatException(BackupFormatException.Reason.DAMAGED, "Bad start month $startMonth in repeating transaction $id")
            Recurring(
                id = o.getLong("id"),
                amount = amount,
                type = TxType.valueOf(o.getString("type")),
                categoryId = o.optLongOrNull("categoryId")?.takeIf { it in categoryIds },
                note = o.optStringOrNull("note"),
                dayOfMonth = day,
                startMonth = startMonth,
                lastAddedMonth = if (o.isNull("lastAddedMonth")) null else o.getInt("lastAddedMonth"),
                active = o.optBoolean("active", true),
                accountId = accountOf(o, "accountId") ?: MAIN_ACCOUNT_ID,
            )
        } ?: emptyList()
        BackupData(
            exportedAt = root.getLong("exportedAt"),
            appVersion = root.optString("appVersion"),
            currency = s.optString("currency", "VND"),
            initialBalance = s.optLongOrNull("initialBalance"),
            initialBalanceEpochDay = s.getLong("initialBalanceEpochDay"),
            categories = categories,
            transactions = transactions,
            recurring = recurring,
            people = people,
            accounts = accounts,
        )
    } catch (e: JSONException) {
        throw BackupFormatException(BackupFormatException.Reason.DAMAGED, e.message ?: "bad JSON", e)
    } catch (e: IllegalArgumentException) {
        throw BackupFormatException(BackupFormatException.Reason.DAMAGED, "unknown value: ${e.message}", e)
    }

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

    /** null when [key] is missing or null. */
    private fun JSONObject.optLongOrNull(key: String): Long? = if (isNull(key)) null else getLong(key)

    /** null when [key] is missing or null. */
    private fun JSONObject.optStringOrNull(key: String): String? = if (isNull(key)) null else getString(key)
}

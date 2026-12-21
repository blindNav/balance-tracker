package app.balancetracker.data

import androidx.room.withTransaction
import app.balancetracker.data.db.Account
import app.balancetracker.data.db.AccountNet
import app.balancetracker.data.db.AppDatabase
import app.balancetracker.data.db.MAIN_ACCOUNT_ID
import kotlinx.coroutines.flow.first

/** An account with its balance on the start date ([opening]) and now ([balance]). */
data class AccountBalance(val account: Account, val opening: Long, val balance: Long)

object AccountBalances {
    /**
     * Every account's balance: its starting balance ([mainInitial], the settings' initial balance,
     * for the main account) plus its change since the start date ([nets]).
     */
    fun of(accounts: List<Account>, mainInitial: Long?, nets: List<AccountNet>): List<AccountBalance> {
        val byId = nets.associate { it.accountId to it.net }
        return accounts.map { a ->
            val opening = a.initialBalance + if (a.isMain) mainInitial ?: 0 else 0
            AccountBalance(a, opening, opening + (byId[a.id] ?: 0))
        }
    }
}

/** Adding, editing and removing accounts. The main account keeps its starting balance in the settings. */
class AccountsRepository(private val db: AppDatabase, private val settings: SettingsStore) {
    private val dao = db.accountDao()

    sealed interface SaveResult {
        data class Saved(val id: Long) : SaveResult
        data class NameTaken(val name: String) : SaveResult
    }

    /**
     * Adds ([existing] == null) or updates an account with its starting balance [opening].
     * Names are unique, ignoring case; only the main account may have a blank name (its default name).
     */
    suspend fun save(existing: Account?, name: String, opening: Long): SaveResult {
        val clean = name.trim()
        require(clean.isNotEmpty() || existing?.isMain == true) { "blank name" }
        val amount = opening.coerceAtLeast(0)
        val result = db.withTransaction {
            if (clean.isNotEmpty() && dao.countSameName(clean, existing?.id ?: -1) > 0) return@withTransaction SaveResult.NameTaken(clean)
            when {
                existing == null -> SaveResult.Saved(dao.insert(Account(name = clean, initialBalance = amount, sortOrder = dao.maxSortOrder() + 1)))
                existing.isMain -> {
                    dao.update(existing.copy(name = clean, initialBalance = 0))
                    SaveResult.Saved(existing.id)
                }
                else -> {
                    dao.update(existing.copy(name = clean, initialBalance = amount))
                    SaveResult.Saved(existing.id)
                }
            }
        }
        if (result is SaveResult.Saved && existing?.isMain == true) {
            settings.setInitialBalance(amount, settings.settings.first().initialBalanceEpochDay)
        }
        return result
    }

    /** The main account cannot be archived. */
    suspend fun setArchived(a: Account, archived: Boolean) {
        if (!a.isMain) dao.update(a.copy(archived = archived))
    }

    /** Deletes [a] if no entry uses it; false = in use or the main account (archive instead). */
    suspend fun deleteIfUnused(a: Account): Boolean = db.withTransaction {
        if (a.isMain || dao.usage(a.id) > 0) return@withTransaction false
        dao.delete(a)
        true
    }

    /** Puts the main account back if it is missing (it always exists; entries default to it). */
    suspend fun ensureMain() = dao.insertIfMissing(Account(id = MAIN_ACCOUNT_ID, name = ""))
}

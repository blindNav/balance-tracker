package app.balancetracker.data

import androidx.room.withTransaction
import app.balancetracker.data.db.AppDatabase
import app.balancetracker.data.db.Person

/** Adding, editing and removing people (the lent / debt screens and the entry form). */
class PeopleRepository(private val db: AppDatabase) {
    private val dao = db.personDao()

    sealed interface SaveResult {
        data class Saved(val id: Long) : SaveResult
        data class NameTaken(val name: String) : SaveResult
    }

    /** Adds ([existing] == null) or updates a person. Names are unique, ignoring case. */
    suspend fun save(existing: Person?, name: String, initialLent: Long, initialDebt: Long): SaveResult = db.withTransaction {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "blank name" }
        if (dao.countSameName(clean, existing?.id ?: -1) > 0) return@withTransaction SaveResult.NameTaken(clean)
        val lent = initialLent.coerceAtLeast(0)
        val debt = initialDebt.coerceAtLeast(0)
        if (existing == null) {
            SaveResult.Saved(dao.insert(Person(name = clean, initialLent = lent, initialDebt = debt)))
        } else {
            dao.update(existing.copy(name = clean, initialLent = lent, initialDebt = debt))
            SaveResult.Saved(existing.id)
        }
    }

    suspend fun setArchived(p: Person, archived: Boolean) = dao.update(p.copy(archived = archived))

    /** Deletes [p] if no entry names them; false = in use (archive instead). */
    suspend fun deleteIfUnused(p: Person): Boolean = db.withTransaction {
        if (dao.usage(p.id) > 0) return@withTransaction false
        dao.delete(p)
        true
    }
}

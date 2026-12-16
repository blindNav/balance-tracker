package app.balancetracker.data

import app.balancetracker.data.db.LoanTotals
import app.balancetracker.data.db.Person

/**
 * What one person owes you and what you owe them: their initial amounts plus their lent / debt
 * entries. [person] null = entries whose person no longer exists.
 */
data class PersonBalance(
    val person: Person?,
    /** Sum of "I lent" entries. */
    val lent: Long = 0,
    /** Sum of "They paid me back" entries. */
    val lentRepaid: Long = 0,
    /** Sum of "I borrowed" entries. */
    val borrowed: Long = 0,
    /** Sum of "I paid back" entries. */
    val debtRepaid: Long = 0,
) {
    val initialLent: Long get() = person?.initialLent ?: 0
    val initialDebt: Long get() = person?.initialDebt ?: 0

    /** Still lent out to them (negative = they paid back more than they owed). */
    val owesYou: Long get() = initialLent + lent - lentRepaid

    /** Still owed to them (negative = you paid back more than you owed). */
    val youOwe: Long get() = initialDebt + borrowed - debtRepaid
}

/** Every person's balance and the totals shown on Home. */
data class LoanSummary(val people: List<PersonBalance>) {
    /** Total lent: what everyone still owes you. */
    val totalLent: Long = people.sumOf { it.owesYou }

    /** Total debt: what you still owe. */
    val totalDebt: Long = people.sumOf { it.youOwe }

    fun of(personId: Long): PersonBalance? = people.firstOrNull { it.person?.id == personId }

    companion object {
        /**
         * [people] in display order, each with its sums from [totals]. Sums of entries without a
         * known person are kept as one extra row (person = null), so the totals still add up.
         */
        fun of(people: List<Person>, totals: List<LoanTotals>): LoanSummary {
            val ids = people.map { it.id }.toSet()
            val byId = totals.filter { it.personId != null && it.personId in ids }.associateBy { it.personId }
            val known = people.map { p ->
                val t = byId[p.id]
                PersonBalance(p, t?.lent ?: 0, t?.lentRepaid ?: 0, t?.borrowed ?: 0, t?.debtRepaid ?: 0)
            }
            val orphans = totals.filter { it.personId == null || it.personId !in ids }
            val unknown = if (orphans.isEmpty()) {
                null
            } else {
                PersonBalance(
                    person = null,
                    lent = orphans.sumOf { it.lent },
                    lentRepaid = orphans.sumOf { it.lentRepaid },
                    borrowed = orphans.sumOf { it.borrowed },
                    debtRepaid = orphans.sumOf { it.debtRepaid },
                )
            }
            return LoanSummary(known + listOfNotNull(unknown))
        }
    }
}

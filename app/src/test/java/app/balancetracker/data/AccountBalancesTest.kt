package app.balancetracker.data

import app.balancetracker.data.db.Account
import app.balancetracker.data.db.AccountNet
import app.balancetracker.data.db.MAIN_ACCOUNT_ID
import org.junit.Assert.assertEquals
import org.junit.Test

class AccountBalancesTest {
    private val main = Account(MAIN_ACCOUNT_ID, "")
    private val bank = Account(2, "Bank", initialBalance = 3_000_000, sortOrder = 1)
    private val cash = Account(3, "Cash", sortOrder = 2, archived = true)

    @Test
    fun main_account_starts_from_the_settings_and_others_from_their_own_balance() {
        val nets = listOf(AccountNet(MAIN_ACCOUNT_ID, -200_000), AccountNet(2, 500_000))
        val b = AccountBalances.of(listOf(main, bank, cash), mainInitial = 1_000_000, nets = nets)
        assertEquals(listOf(1_000_000L, 3_000_000L, 0L), b.map { it.opening })
        assertEquals(listOf(800_000L, 3_500_000L, 0L), b.map { it.balance })
        assertEquals(listOf(main, bank, cash), b.map { it.account })
    }

    @Test
    fun no_initial_balance_yet_counts_as_zero_and_unknown_accounts_are_ignored() {
        val b = AccountBalances.of(listOf(main), mainInitial = null, nets = listOf(AccountNet(MAIN_ACCOUNT_ID, 50), AccountNet(99, 7)))
        assertEquals(listOf(50L), b.map { it.balance })
    }
}

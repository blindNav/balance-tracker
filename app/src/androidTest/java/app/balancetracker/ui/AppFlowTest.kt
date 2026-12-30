package app.balancetracker.ui

import android.os.Build
import android.os.SystemClock
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isNotSelected
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToLog
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.balancetracker.appContainer
import app.balancetracker.data.SeedCategories
import app.balancetracker.data.db.Account
import app.balancetracker.data.db.BankLoan
import app.balancetracker.data.db.BankLoanRate
import app.balancetracker.data.db.Recurring
import app.balancetracker.data.db.RepaymentMethod
import app.balancetracker.data.db.TxType
import app.balancetracker.data.db.Txn
import app.balancetracker.data.recurring.monthIndex
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.YearMonth

/**
 * The main path through the app, from a fresh install: onboarding, add spending, set a budget,
 * see the warning, find the transaction in History by amount.
 * Wipes the app's data first, so it runs only on an emulator.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AppFlowTest {
    @get:Rule
    val rule = createEmptyComposeRule()
    private var scenario: ActivityScenario<MainActivity>? = null

    private val container get() = InstrumentationRegistry.getInstrumentation().targetContext.appContainer

    @Before
    fun freshInstall() {
        assumeTrue("Wipes app data: emulator only", Build.FINGERPRINT.contains("generic") || Build.HARDWARE.contains("ranchu"))
        val c = container
        runBlocking {
            c.db.clearAllTables()
            c.db.categoryDao().insertAll(SeedCategories.all)
            c.accountsRepo.ensureMain() // a new database starts with it
            c.settingsStore.clearAll()
        }
        c.lastDeleted.value = null
        resetLanguage()
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun close() {
        scenario?.close()
        resetLanguage()
    }

    /** The language choice outlives the app data (AppCompat / Android keep it): back to the phone's. */
    private fun resetLanguage() =
        InstrumentationRegistry.getInstrumentation().runOnMainSync { Languages.apply(AppLanguage.SYSTEM) }

    private fun field(label: String) = rule.onNode(hasSetTextAction() and hasText(label))
    /** Scrolls the node into view first (the test emulator's screen is small), then clicks it. */
    private fun click(text: String) {
        val node = rule.onAllNodes(hasText(text) and hasClickAction()).onFirst()
        runCatching { node.performScrollTo() } // fails only when it is not in a scrolling list
        node.performClick()
    }
    private fun waitFor(text: String, substring: Boolean = false) =
        rule.waitUntilAtLeastOneExists(hasText(text, substring = substring), 5_000)

    /** On failure, logs what was on screen (adb logcat -s AppFlowTest). */
    private fun logScreenOnFailure(block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            runCatching { rule.onRoot().printToLog("AppFlowTest") }
            throw e
        }
    }

    /** Onboarding with 5.000.000 ₫, then one 45.000 ₫ "Food" transaction. Ends on Home. */
    private fun setUpWithOneFoodTransaction() {
        waitFor("Set up Balance Tracker")
        field("Current balance (VND)").performTextInput("5000000")
        click("Save")
        waitFor("✅", substring = true) // saved: Finish is enabled now
        click("Finish")

        waitFor("This month") // Home
        waitFor("5.000.000 ₫")
        rule.onNodeWithContentDescription("Add transaction").performClick()
        waitFor("Amount (VND)")
        field("Amount (VND)").performTextInput("45000")
        click("Food")
        click("Save")
        waitFor("4.955.000 ₫")
    }

    /**
     * A new person who already owed 100.000 ₫, then "I lent" 500.000 ₫: the balance drops, spending
     * does not, and the person owes 600.000 ₫.
     */
    @Test
    fun lend_to_a_new_person() = logScreenOnFailure {
        setUpWithOneFoodTransaction()
        rule.onNodeWithContentDescription("Add transaction").performClick()
        waitFor("Amount (VND)")
        click("Lent / debt")
        click("New person")
        field("Name").performTextInput("Chi")
        field("Already owes you (optional)").performTextInput("100000")
        rule.onAllNodes(hasText("Save") and hasClickAction() and hasAnyAncestor(isDialog())).onFirst().performClick()
        waitFor("Chi: Owes you 100.000 ₫")
        field("Amount (VND)").performTextInput("500000")
        click("Save")

        waitFor("4.455.000 ₫") // balance 4.955.000 − 500.000
        assertEquals("spending unchanged", 0, rule.onAllNodes(hasText("545.000 ₫")).fetchSemanticsNodes().size)
        rule.onNode(hasScrollToKeyAction()).performScrollToKey("loans") // below the fold on the test screen
        waitFor("600.000 ₫") // total lent
        click("See people →")
        waitFor("Owes you 600.000 ₫")
        click("Chi")
        waitFor("Owes you now")
        rule.onNodeWithText("Lent to Chi").assertExists()
    }

    /**
     * A second account "Cash" with 200.000 ₫, a transfer of 300.000 ₫ to it, then spending from it:
     * the total moves only with the spending, each account shows its own balance.
     */
    @Test
    fun add_an_account_transfer_and_spend_from_it() = logScreenOnFailure {
        setUpWithOneFoodTransaction() // 4.955.000 ₫ in the main account
        rule.onNodeWithContentDescription("Settings").performClick()
        click("Accounts and transfers →")
        waitFor("Total balance")
        rule.onNodeWithContentDescription("Add account").performClick()
        field("Name").performTextInput("Cash")
        field("Starting balance").performTextInput("200000")
        rule.onAllNodes(hasText("Save") and hasClickAction() and hasAnyAncestor(isDialog())).onFirst().performClick()
        waitFor("5.155.000 ₫") // total = 4.955.000 + 200.000

        click("Transfer")
        waitFor("New transfer")
        field("Amount (VND)").performTextInput("300000")
        waitFor("Moves money from Main account to Cash", substring = true) // picked by default once the accounts are loaded
        click("Save")
        waitFor("500.000 ₫") // Cash
        waitFor("4.655.000 ₫") // main account
        waitFor("5.155.000 ₫") // the total does not change

        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithContentDescription("Back").performClick()
        waitFor("This month") // Home
        rule.onNodeWithContentDescription("Add transaction").performClick()
        waitFor("Amount (VND)")
        field("Amount (VND)").performTextInput("50000")
        click("Food")
        // During navigation, the outgoing Home card can also contain "Cash". Pick the account chip.
        rule.onNode(hasText("Cash") and isNotSelected()).performScrollTo().performClick()
        waitFor("Balance now: 500.000 ₫")
        click("Save")
        waitFor("5.105.000 ₫") // total − 50.000
        waitFor("450.000 ₫") // Cash
        rule.onNodeWithText("Main account").assertExists()
        // Adding Cash raised the opening total. The transfer itself left the total unchanged.
        val rows = runBlocking { container.db.txnDao().getAll() }
        assertEquals(listOf(5_155_000L, 5_155_000L, 5_105_000L), rows.map { it.balanceAfter })
    }

    /**
     * Settings → Bank loans: add a loan paid into the account (balance up, not income), record the
     * first payment from the schedule: principal lowers the balance and the debt, interest is spending.
     */
    @Test
    fun add_a_bank_loan_and_record_a_payment() = logScreenOnFailure {
        setUpWithOneFoodTransaction() // 4.955.000 ₫
        rule.onNodeWithContentDescription("Settings").performClick()
        click("Bank loans →")
        waitFor("No loans yet.")
        rule.onNodeWithContentDescription("Add loan").performClick()
        waitFor("New loan")
        field("Name").performTextInput("Car loan")
        field("Amount borrowed").performTextInput("12000000")
        field("Months").performTextInput("12")
        field("Interest % a year").performTextInput("12")
        click("Interest by actual days") // off: 12 % / 12 = 1 % a month, whatever the month's length
        // decreasing balance: 1.000.000 principal + 120.000 interest first
        waitFor("1.120.000 ₫")
        click("Save")

        waitFor("Record payment")
        waitFor("12.000.000 ₫") // still owed
        click("Record payment")
        waitFor("Filled in from the schedule", substring = true)
        waitFor("Total: 1.120.000 ₫")
        click("Save")
        waitFor("11.000.000 ₫") // still owed after the principal
        rule.onNode(hasScrollToKeyAction()).performScrollToKey("i1") // the payments list is below the cards
        waitFor("Paid")

        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithContentDescription("Back").performClick()
        waitFor("This month") // Home
        // 4.955.000 + 12.000.000 received − 1.000.000 principal − 120.000 interest
        waitFor("15.835.000 ₫")
        waitFor("165.000 ₫") // today's spending: 45.000 food + 120.000 interest
        rule.onNode(hasScrollToKeyAction()).performScrollToKey("bankloans")
        waitFor("Next: Car loan", substring = true)
        rule.onNode(hasScrollToKeyAction()).performScrollToKey("recent")
        waitFor("Principal · payment 1")
        waitFor("Interest · payment 1")
    }

    /** Settings → Language → Tiếng Việt: the open screens switch at once, and stay switched. */
    @Test
    fun switch_to_vietnamese() = logScreenOnFailure {
        setUpWithOneFoodTransaction()
        rule.onNodeWithContentDescription("Settings").performClick()
        click("Tiếng Việt")
        waitFor("Ngôn ngữ") // the Settings screen again, now in Vietnamese
        waitFor("Theo ngôn ngữ điện thoại")
        rule.onNodeWithContentDescription("Quay lại").performClick()
        waitFor("Số dư")
        waitFor("4.955.000 ₫") // amounts look the same in both languages

        // Back to the phone's language here, with the screen open: the change reaches the app
        // asynchronously, and the next test must not start in Vietnamese.
        rule.onNodeWithContentDescription("Cài đặt").performClick()
        click("Theo ngôn ngữ điện thoại")
        waitFor("Language")
        waitFor("Phone language")
    }

    @Test
    fun onboarding_add_budget_history() = logScreenOnFailure {
        setUpWithOneFoodTransaction()

        rule.onNodeWithContentDescription("Settings").performClick()
        rule.onNodeWithText("Categories and budgets →").performScrollTo().performClick()
        waitFor("Food")
        click("Food")
        field("Monthly budget (optional)").performTextInput("40000")
        click("Save")
        waitFor("Budget 40.000 ₫ / month")
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithContentDescription("Back").performClick()
        waitFor("Over budget: Food")

        click("History")
        waitFor("Search note, category, person or amount")
        field("Search note, category, person or amount").performTextInput("45.000")
        waitFor("1 transaction")
        rule.onNodeWithText("-45.000 ₫").assertExists()
        rule.onNodeWithText("Balance after: 4.955.000 ₫").assertExists()
    }

    /**
     * An entry whose category was archived later can still be edited and saved as it is,
     * and a deleted entry comes back with "Undo".
     */
    @Test
    fun edit_entry_of_archived_category_then_delete_and_undo() = logScreenOnFailure {
        setUpWithOneFoodTransaction()
        runBlocking {
            val dao = container.db.categoryDao()
            dao.update(dao.getAll().first { it.name == "Food" }.copy(archived = true))
        }

        click("History")
        waitFor("1 transaction")
        click("-45.000 ₫") // the row
        waitFor("Edit transaction")
        waitFor("Food (archived)") // still offered, and still selected:
        rule.onNode(hasText("Save") and hasClickAction()).assertIsEnabled()
        field("Note (optional)").performTextInput("pho")
        click("Save")
        waitFor("1 transaction") // back in History
        rule.onNodeWithText("pho").assertExists()

        click("-45.000 ₫")
        waitFor("Edit transaction")
        rule.onNodeWithContentDescription("Delete").performClick()
        waitFor("Delete this transaction?")
        click("Delete")
        waitFor("Transaction deleted")
        waitFor("0 transactions")
        click("Undo")
        waitFor("1 transaction")
        rule.onNodeWithText("pho").assertExists()
        click("Home")
        waitFor("4.955.000 ₫")
    }

    @Test
    fun restore_fills_missing_balances_even_if_settings_are_unchanged() = runBlocking {
        container.settingsStore.setInitialBalance(5_000, -1)
        val data = container.backup.snapshot().copy(
            transactions = listOf(
                Txn(1, 100, TxType.EXPENSE, 1, null),
                Txn(2, 20, TxType.INCOME, 2, null, balanceAfter = 123),
            ),
        )
        container.backup.restore(data)
        assertEquals(listOf(4_900L, 4_920L), container.db.txnDao().getAll().map { it.balanceAfter })
    }

    /** With History open and filtered: a deleted account, then a restore without the category, clear the filter. */
    @Test
    fun history_drops_filters_that_no_longer_exist() = logScreenOnFailure {
        setUpWithOneFoodTransaction()
        val cash = Account(2, "Cash")
        runBlocking { container.db.accountDao().insertAllKeepIds(listOf(cash)) }
        click("History")
        waitFor("1 transaction")
        click("Cash")
        waitFor("0 transactions")
        waitFor("Reset filters")
        runBlocking { container.accountsRepo.deleteIfUnused(cash) }
        waitFor("1 transaction")
        rule.onNodeWithText("Reset filters").assertDoesNotExist()

        click("Spending") // only spending categories: Food is on the screen
        rule.onAllNodes(hasText("Food") and isNotSelected() and hasClickAction()).onFirst().performClick()
        rule.waitUntilAtLeastOneExists(hasText("Any category") and isNotSelected(), 5_000)
        runBlocking {
            val data = container.backup.snapshot()
            container.restoreBackup(data.copy(categories = data.categories.filter { it.name != "Food" }, transactions = data.transactions.map { it.copy(categoryId = null) }))
        }
        rule.waitUntilAtLeastOneExists(hasText("Any category") and isSelected(), 5_000)
        waitFor("1 transaction")

        click("Income")
        waitFor("0 transactions")
        click("Reset filters")
        waitFor("1 transaction")
    }

    /** A loan whose account an older version let you delete: the form asks for another one before it saves. */
    @Test
    fun loan_payment_asks_for_an_account_when_its_own_was_deleted() = logScreenOnFailure {
        setUpWithOneFoodTransaction() // 4.955.000 ₫
        runBlocking {
            val loan = BankLoan(name = "House", principal = 1_000_000, startEpochDay = 20_000, termMonths = 1, method = RepaymentMethod.EQUAL_PRINCIPAL, firstDueEpochDay = 20_031, accountId = 2)
            val id = container.db.bankLoanDao().insert(loan)
            container.db.bankLoanDao().insertRates(listOf(BankLoanRate(loanId = id, fromEpochDay = 20_000, annualRateBp = 0)))
        }
        rule.onNodeWithContentDescription("Settings").performClick()
        click("Bank loans →")
        waitFor("House")
        click("House")
        waitFor("Record payment")
        click("Record payment")
        waitFor("The account used before was deleted", substring = true)
        rule.onNode(hasText("Save") and hasClickAction()).assertIsNotEnabled()
        click("Main account")
        rule.onNode(hasText("Save") and hasClickAction()).assertIsEnabled()
        click("Save")
        rule.waitUntil(5_000) { runBlocking { container.db.txnDao().getAll().size } == 2 }
        val balances = runBlocking { container.accountBalances.first() }
        assertEquals(listOf(3_955_000L), balances.map { it.balance })
    }

    @Test
    fun settings_say_when_a_restore_paused_auto_backup() = logScreenOnFailure {
        setUpWithOneFoodTransaction()
        runBlocking {
            container.settingsStore.setBackupUri("content://none/backup")
            container.settingsStore.setAutoBackup(true)
        }
        rule.onNodeWithContentDescription("Settings").performClick()
        waitFor("Back up automatically")
        runBlocking { container.restoreBackup(container.backup.snapshot()) }
        waitFor("This file still has the backup from before the restore", substring = true)
        rule.onNodeWithText("Back up automatically").assertDoesNotExist()
        rule.onNodeWithText("Back up now").assertExists()
    }

    /** The process can stay alive for days: a repeating transaction that became due is added on return. */
    @Test
    fun repeating_transaction_is_added_when_the_app_comes_back_to_the_foreground() {
        fun notes() = runBlocking { container.db.txnDao().getAll() }.map { it.note }
        scenario!!.moveToState(Lifecycle.State.CREATED) // in the background, still running
        runBlocking {
            container.settingsStore.setInitialBalance(50_000, 0)
            container.db.recurringDao().insert(
                // day 1 of this month: due on any day the test runs
                Recurring(amount = 10_000_000, type = TxType.INCOME, categoryId = null, note = "Salary", dayOfMonth = 1, startMonth = YearMonth.now().monthIndex()),
            )
        }
        assertEquals(emptyList<String?>(), notes())

        scenario!!.moveToState(Lifecycle.State.RESUMED)
        val deadline = SystemClock.uptimeMillis() + 5_000
        while (notes().isEmpty() && SystemClock.uptimeMillis() < deadline) Thread.sleep(50)
        assertEquals(listOf<String?>("Salary"), notes())
        assertEquals(10_050_000L, runBlocking { container.db.txnDao().getAll().single().balanceAfter })
    }

    /** Rotation recreates the activity: an open category dialog and what was typed in it stay. */
    @Test
    fun category_dialog_survives_rotation() = logScreenOnFailure {
        setUpWithOneFoodTransaction()
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.onNodeWithText("Categories and budgets →").performScrollTo().performClick()
        waitFor("Food")
        click("Food")
        waitFor("Edit category")
        field("Monthly budget (optional)").performTextInput("40000")
        waitFor("40.000 ₫")

        scenario!!.recreate()

        waitFor("Edit category")
        waitFor("40.000 ₫")
        click("Save")
        waitFor("Budget 40.000 ₫ / month")
    }
}

package app.balancetracker.ui

import android.os.Build
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToLog
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.balancetracker.appContainer
import app.balancetracker.data.SeedCategories
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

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

    @Before
    fun freshInstall() {
        assumeTrue("Wipes app data: emulator only", Build.FINGERPRINT.contains("generic") || Build.HARDWARE.contains("ranchu"))
        val c = InstrumentationRegistry.getInstrumentation().targetContext.appContainer
        runBlocking {
            c.db.clearAllTables()
            c.db.categoryDao().insertAll(SeedCategories.all)
            c.settingsStore.clearAll()
        }
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun close() { scenario?.close() }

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

    @Test
    fun onboarding_add_budget_history() = logScreenOnFailure {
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
        waitFor("Search note, category or amount")
        field("Search note, category or amount").performTextInput("45.000")
        waitFor("1 transaction")
        rule.onNodeWithText("-45.000 ₫").assertExists()
    }
}

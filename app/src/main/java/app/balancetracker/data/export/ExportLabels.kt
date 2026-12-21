package app.balancetracker.data.export

import app.balancetracker.data.db.Account
import app.balancetracker.data.db.LoanKind
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

/**
 * Words written into the exports, in the app language. The defaults are English (the layout of
 * Personal_Balance_Tracker.xlsx); ExportRepository fills them from string resources.
 * Formulas do not depend on them: sheet references use [monthNames] / [summarySheet] as given.
 */
data class ExportLabels(
    /** January … December, used as sheet names (≤ 31 characters, no : \ / ? * [ ]). */
    val monthNames: List<String> = Month.entries.map { it.getDisplayName(TextStyle.FULL, Locale.ENGLISH) },
    val summarySheet: String = "Summary",
    val transactionsSheet: String = "Transactions",
    /** %1$s = month name, %2$d = year. */
    val monthTitle: String = "%1\$s %2\$d — daily spending",
    val monthlyIncome: String = "Monthly income",
    val openingBalance: String = "Opening balance",
    val totalIncome: String = "Total income",
    val totalSpending: String = "Total spending",
    val incomeLessSpending: String = "Income less spending",
    val remainingBalance: String = "Remaining balance",
    val lentDebtNet: String = "Lent / debt (net)",
    val day: String = "Day",
    val extraMoney: String = "Extra money",
    val noCategory: String = "No category",
    val dailySpending: String = "Daily spending",
    val runningBalance: String = "Running balance",
    val lentDebt: String = "Lent / debt",
    val monthTotal: String = "Month total",
    /** %1$d = year. */
    val summaryTitle: String = "Personal balance tracker %1\$d",
    val currency: String = "Currency",
    val startingBalance: String = "Starting balance",
    val month: String = "Month",
    val income: String = "Income",
    val spending: String = "Spending",
    val closingBalance: String = "Closing balance",
    val annualTotal: String = "Annual total",
    val spendingByCategory: String = "Spending by category",
    val date: String = "Date",
    val time: String = "Time",
    val type: String = "Type",
    val categoryOrPerson: String = "Category / person",
    val amount: String = "Amount",
    val note: String = "Note",
    val counted: String = "Counted",
    val person: String = "Person",
    val category: String = "Category",
    val unknownPerson: String = "Unknown person",
    val lent: String = "Lent",
    val lentRepaid: String = "Lent repaid",
    val borrowed: String = "Borrowed",
    val debtRepaid: String = "Debt repaid",
    val yes: String = "yes",
    val no: String = "no",
    val balanceOnly: String = "balance only",
    val noOwnTransfer: String = "no (own transfer)",
    val noBeforeStart: String = "no (before start date)",
    val account: String = "Account",
    val toAccount: String = "To account",
    val transfer: String = "Transfer",
    val noTransfer: String = "no (transfer)",
    /** Name of the main account while it has none of its own. */
    val mainAccount: String = "Main account",
    val unknownAccount: String = "Unknown account",
) {
    fun accountName(a: Account): String = a.name.ifBlank { mainAccount }

    fun accountOrUnknown(names: Map<Long, String>, id: Long): String = names[id] ?: unknownAccount

    fun loan(kind: LoanKind): String = when (kind) {
        LoanKind.LEND -> lent
        LoanKind.LENT_REPAID -> lentRepaid
        LoanKind.BORROW -> borrowed
        LoanKind.DEBT_REPAID -> debtRepaid
    }
}

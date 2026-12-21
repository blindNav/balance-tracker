package app.balancetracker.ui

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.balancetracker.appContainer
import app.balancetracker.ui.accounts.AccountsScreen
import app.balancetracker.ui.bankloans.BankLoanEditScreen
import app.balancetracker.ui.bankloans.BankLoanScreen
import app.balancetracker.ui.bankloans.BankLoansScreen
import app.balancetracker.ui.bankloans.LoanPaymentScreen
import app.balancetracker.ui.categories.CategoriesScreen
import app.balancetracker.ui.day.DayScreen
import app.balancetracker.ui.loans.LoansScreen
import app.balancetracker.ui.loans.PersonScreen
import app.balancetracker.ui.onboarding.OnboardingScreen
import app.balancetracker.ui.recurring.RecurringScreen
import app.balancetracker.ui.settings.SettingsScreen
import app.balancetracker.ui.theme.BalanceTheme
import app.balancetracker.ui.txn.TxnEditScreen
import java.time.LocalDate

/** AppCompatActivity: applies the in-app language (AppCompatDelegate) on every Android version. */
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BalanceTheme {
                Surface(Modifier.fillMaxSize()) { AppRoot() }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        appContainer.onForeground()
    }
}

object Routes {
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val SETTINGS = "settings"
    const val CATEGORIES = "categories"
    const val RECURRING = "recurring"
    const val LOANS = "loans"
    const val ACCOUNTS = "accounts"
    const val PERSON = "person/{id}"
    const val TXN = "txn?id={id}&date={date}&person={person}&transfer={transfer}"
    const val DAY = "day/{date}"
    const val BANK_LOANS = "bankloans"
    const val BANK_LOAN = "bankloan/{id}"
    const val BANK_LOAN_EDIT = "bankloanedit?id={id}"
    const val LOAN_PAYMENT = "loanpayment/{loan}/{no}"

    /**
     * id = null → add a new transaction (on [date] if given, else now; a lent / debt entry for
     * [person] if given; a transfer between accounts if [transfer]).
     */
    fun txn(id: Long? = null, date: LocalDate? = null, person: Long? = null, transfer: Boolean = false) =
        "txn?id=${id ?: -1}&date=${date?.toEpochDay() ?: Long.MIN_VALUE}&person=${person ?: -1}&transfer=$transfer"

    fun day(date: LocalDate) = "day/${date.toEpochDay()}"

    fun person(id: Long) = "person/$id"

    fun bankLoan(id: Long) = "bankloan/$id"

    /** id = null → add a new loan. */
    fun bankLoanEdit(id: Long? = null) = "bankloanedit?id=${id ?: -1}"

    fun loanPayment(loanId: Long, no: Int) = "loanpayment/$loanId/$no"
}

@Composable
private fun AppRoot() {
    val container = LocalContext.current.appContainer
    val settings by container.settingsStore.settings.collectAsStateWithLifecycle(initialValue = null)
    val loaded = settings
    if (loaded == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    } else {
        val start = remember { if (loaded.onboardingDone) Routes.HOME else Routes.ONBOARDING }
        AppNav(start)
    }
}

@Composable
private fun AppNav(startDestination: String) {
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = startDestination) {
        composable(Routes.ONBOARDING) {
            OnboardingScreen(
                onFinished = {
                    nav.navigate(Routes.HOME) { popUpTo(Routes.ONBOARDING) { inclusive = true } }
                },
            )
        }
        composable(Routes.HOME) { entry ->
            MainScreen(
                onOpenSettings = { entry.ifResumed { nav.navigate(Routes.SETTINGS) } },
                onAdd = { entry.ifResumed { nav.navigate(Routes.txn()) } },
                onOpenTxn = { entry.ifResumed { nav.navigate(Routes.txn(it)) } },
                onOpenDay = { entry.ifResumed { nav.navigate(Routes.day(it)) } },
                onOpenLoans = { entry.ifResumed { nav.navigate(Routes.LOANS) } },
                onOpenAccounts = { entry.ifResumed { nav.navigate(Routes.ACCOUNTS) } },
                onTransfer = { entry.ifResumed { nav.navigate(Routes.txn(transfer = true)) } },
                onOpenBankLoans = { entry.ifResumed { nav.navigate(Routes.BANK_LOANS) } },
            )
        }
        composable(Routes.DAY, arguments = listOf(navArgument("date") { type = NavType.LongType })) { entry ->
            DayScreen(
                initialEpochDay = entry.arguments?.getLong("date") ?: LocalDate.now().toEpochDay(),
                onBack = { entry.ifResumed { nav.popBackStack() } },
                onOpenTxn = { entry.ifResumed { nav.navigate(Routes.txn(it)) } },
                onAdd = { entry.ifResumed { nav.navigate(Routes.txn(date = it)) } },
            )
        }
        composable(
            Routes.TXN,
            arguments = listOf(
                navArgument("id") { type = NavType.LongType; defaultValue = -1L },
                navArgument("date") { type = NavType.LongType; defaultValue = Long.MIN_VALUE },
                navArgument("person") { type = NavType.LongType; defaultValue = -1L },
                navArgument("transfer") { type = NavType.BoolType; defaultValue = false },
            ),
        ) { entry ->
            val id = entry.arguments?.getLong("id")?.takeIf { it > 0 }
            val date = entry.arguments?.getLong("date")?.takeIf { it != Long.MIN_VALUE }?.let(LocalDate::ofEpochDay)
            val person = entry.arguments?.getLong("person")?.takeIf { it > 0 }
            val transfer = entry.arguments?.getBoolean("transfer") ?: false
            TxnEditScreen(
                id = id,
                presetDate = date,
                presetPersonId = person,
                presetTransfer = transfer,
                onBack = { entry.ifResumed { nav.popBackStack() } },
                // a bank loan's row is changed with its loan: open the payment (or the loan) instead
                onOpenBankLoanRow = { loanId, no ->
                    nav.navigate(if (no != null) Routes.loanPayment(loanId, no) else Routes.bankLoan(loanId)) {
                        popUpTo(Routes.TXN) { inclusive = true }
                    }
                },
            )
        }
        composable(Routes.SETTINGS) { entry ->
            SettingsScreen(
                onBack = { entry.ifResumed { nav.popBackStack() } },
                onOpenCategories = { entry.ifResumed { nav.navigate(Routes.CATEGORIES) } },
                onOpenRecurring = { entry.ifResumed { nav.navigate(Routes.RECURRING) } },
                onOpenLoans = { entry.ifResumed { nav.navigate(Routes.LOANS) } },
                onOpenAccounts = { entry.ifResumed { nav.navigate(Routes.ACCOUNTS) } },
                onOpenBankLoans = { entry.ifResumed { nav.navigate(Routes.BANK_LOANS) } },
            )
        }
        composable(Routes.ACCOUNTS) { entry ->
            AccountsScreen(
                onBack = { entry.ifResumed { nav.popBackStack() } },
                onTransfer = { entry.ifResumed { nav.navigate(Routes.txn(transfer = true)) } },
            )
        }
        composable(Routes.LOANS) { entry ->
            LoansScreen(
                onBack = { entry.ifResumed { nav.popBackStack() } },
                onOpenPerson = { entry.ifResumed { nav.navigate(Routes.person(it)) } },
            )
        }
        composable(Routes.PERSON, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
            PersonScreen(
                personId = entry.arguments?.getLong("id") ?: -1,
                onBack = { entry.ifResumed { nav.popBackStack() } },
                onOpenTxn = { entry.ifResumed { nav.navigate(Routes.txn(it)) } },
                onAdd = { entry.ifResumed { nav.navigate(Routes.txn(person = it)) } },
            )
        }
        composable(Routes.BANK_LOANS) { entry ->
            BankLoansScreen(
                onBack = { entry.ifResumed { nav.popBackStack() } },
                onOpen = { entry.ifResumed { nav.navigate(Routes.bankLoan(it)) } },
                onAdd = { entry.ifResumed { nav.navigate(Routes.bankLoanEdit()) } },
            )
        }
        composable(Routes.BANK_LOAN, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
            val id = entry.arguments?.getLong("id") ?: -1
            BankLoanScreen(
                id = id,
                onBack = { entry.ifResumed { nav.popBackStack() } },
                onEdit = { entry.ifResumed { nav.navigate(Routes.bankLoanEdit(id)) } },
                onPay = { no -> entry.ifResumed { nav.navigate(Routes.loanPayment(id, no)) } },
            )
        }
        composable(
            Routes.BANK_LOAN_EDIT,
            arguments = listOf(navArgument("id") { type = NavType.LongType; defaultValue = -1L }),
        ) { entry ->
            val id = entry.arguments?.getLong("id")?.takeIf { it > 0 }
            BankLoanEditScreen(
                id = id,
                onBack = { entry.ifResumed { nav.popBackStack() } },
                // a new loan opens its screen in place of the form; an edited one goes back to it
                onSaved = { saved ->
                    if (id == null) {
                        nav.navigate(Routes.bankLoan(saved)) { popUpTo(Routes.BANK_LOAN_EDIT) { inclusive = true } }
                    } else {
                        nav.popBackStack()
                    }
                },
                onDeleted = { if (!nav.popBackStack(Routes.BANK_LOANS, inclusive = false)) nav.popBackStack(Routes.HOME, inclusive = false) },
            )
        }
        composable(
            Routes.LOAN_PAYMENT,
            arguments = listOf(navArgument("loan") { type = NavType.LongType }, navArgument("no") { type = NavType.IntType }),
        ) { entry ->
            LoanPaymentScreen(
                loanId = entry.arguments?.getLong("loan") ?: -1,
                no = entry.arguments?.getInt("no") ?: 1,
                onBack = { entry.ifResumed { nav.popBackStack() } },
            )
        }
        composable(Routes.CATEGORIES) { entry -> CategoriesScreen(onBack = { entry.ifResumed { nav.popBackStack() } }) }
        composable(Routes.RECURRING) { entry -> RecurringScreen(onBack = { entry.ifResumed { nav.popBackStack() } }) }
    }
}

/**
 * Runs [action] only while this screen is the one in front. A double tap would otherwise open a
 * screen twice, or go back twice (past Home).
 */
private inline fun NavBackStackEntry.ifResumed(action: () -> Unit) {
    if (lifecycle.currentState == Lifecycle.State.RESUMED) action()
}

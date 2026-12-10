package app.balancetracker.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.balancetracker.appContainer
import app.balancetracker.ui.categories.CategoriesScreen
import app.balancetracker.ui.day.DayScreen
import app.balancetracker.ui.onboarding.OnboardingScreen
import app.balancetracker.ui.recurring.RecurringScreen
import app.balancetracker.ui.settings.SettingsScreen
import app.balancetracker.ui.theme.BalanceTheme
import app.balancetracker.ui.txn.TxnEditScreen
import java.time.LocalDate

class MainActivity : ComponentActivity() {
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
    const val TXN = "txn?id={id}&date={date}"
    const val DAY = "day/{date}"

    /** id = null → add a new transaction (on [date] if given, else now). */
    fun txn(id: Long? = null, date: LocalDate? = null) =
        "txn?id=${id ?: -1}&date=${date?.toEpochDay() ?: Long.MIN_VALUE}"

    fun day(date: LocalDate) = "day/${date.toEpochDay()}"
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
        composable(Routes.HOME) {
            MainScreen(
                onOpenSettings = { nav.navigate(Routes.SETTINGS) },
                onAdd = { nav.navigate(Routes.txn()) },
                onOpenTxn = { nav.navigate(Routes.txn(it)) },
                onOpenDay = { nav.navigate(Routes.day(it)) },
            )
        }
        composable(Routes.DAY, arguments = listOf(navArgument("date") { type = NavType.LongType })) { entry ->
            DayScreen(
                initialEpochDay = entry.arguments?.getLong("date") ?: LocalDate.now().toEpochDay(),
                onBack = { nav.popBackStack() },
                onOpenTxn = { nav.navigate(Routes.txn(it)) },
                onAdd = { nav.navigate(Routes.txn(date = it)) },
            )
        }
        composable(
            Routes.TXN,
            arguments = listOf(
                navArgument("id") { type = NavType.LongType; defaultValue = -1L },
                navArgument("date") { type = NavType.LongType; defaultValue = Long.MIN_VALUE },
            ),
        ) { entry ->
            val id = entry.arguments?.getLong("id")?.takeIf { it > 0 }
            val date = entry.arguments?.getLong("date")?.takeIf { it != Long.MIN_VALUE }?.let(LocalDate::ofEpochDay)
            TxnEditScreen(id = id, presetDate = date, onBack = { nav.popBackStack() })
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                onBack = { nav.popBackStack() },
                onOpenCategories = { nav.navigate(Routes.CATEGORIES) },
                onOpenRecurring = { nav.navigate(Routes.RECURRING) },
            )
        }
        composable(Routes.CATEGORIES) { CategoriesScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.RECURRING) { RecurringScreen(onBack = { nav.popBackStack() }) }
    }
}

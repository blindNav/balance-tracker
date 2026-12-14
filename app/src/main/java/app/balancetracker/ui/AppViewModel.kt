package app.balancetracker.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.balancetracker.AppContainer
import app.balancetracker.appContainer
import kotlinx.coroutines.flow.SharingStarted
import java.time.LocalDate

/** A ViewModel of this nav destination, created from the app's [AppContainer] the first time. */
@Composable
inline fun <reified VM : ViewModel> appViewModel(crossinline create: (AppContainer) -> VM): VM {
    val container = LocalContext.current.appContainer
    return viewModel(factory = viewModelFactory { initializer { create(container) } })
}

/** Today's date; changes at midnight and when the app returns to the foreground. */
@Composable
fun rememberToday(): LocalDate {
    val dates = LocalContext.current.appContainer.today.date
    return dates.collectAsStateWithLifecycle(initialValue = LocalDate.now()).value
}

/** Keep upstream flows 5 s after the screen stops collecting (survives rotation without re-querying). */
internal val whileSubscribed = SharingStarted.WhileSubscribed(5_000)

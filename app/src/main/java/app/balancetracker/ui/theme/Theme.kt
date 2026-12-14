package app.balancetracker.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/**
 * Income / spending text colors. The light-theme shades are about 3:1 on a dark surface, below the
 * 4.5:1 minimum for text, so the dark theme uses lighter ones (about 8.5:1 and 5.7:1 on #1C1B1F).
 */
private class MoneyColors(val income: Color, val expense: Color)

private val LightMoney = MoneyColors(income = Color(0xFF2E7D32), expense = Color(0xFFC62828))
private val DarkMoney = MoneyColors(income = Color(0xFF81C784), expense = Color(0xFFE57373))
private val LocalMoneyColors = staticCompositionLocalOf { LightMoney }

val IncomeColor: Color
    @Composable @ReadOnlyComposable get() = LocalMoneyColors.current.income

val ExpenseColor: Color
    @Composable @ReadOnlyComposable get() = LocalMoneyColors.current.expense

@Composable
fun BalanceTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme(primary = Color(0xFF81C784))
        else -> lightColorScheme(primary = Color(0xFF1B5E20))
    }
    CompositionLocalProvider(LocalMoneyColors provides if (dark) DarkMoney else LightMoney) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

package app.balancetracker.ui.categories

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.data.db.TxType
import app.balancetracker.ui.CategoriesViewModel
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.BackTopBar

/** Read-only list for now; add / rename / archive comes in P5. */
@Composable
fun CategoriesScreen(onBack: () -> Unit) {
    val vm = appViewModel { CategoriesViewModel(it) }
    val categories by vm.categories.collectAsStateWithLifecycle()

    Scaffold(topBar = { BackTopBar("Categories", onBack) }) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            for (type in listOf(TxType.INCOME, TxType.EXPENSE)) {
                item {
                    Text(
                        if (type == TxType.INCOME) "Income" else "Spending",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(PaddingValues(start = 16.dp, top = 16.dp, bottom = 4.dp)),
                    )
                }
                items(categories.filter { it.type == type }, key = { it.id }) { c ->
                    ListItem(
                        leadingContent = { Box(Modifier.size(16.dp).background(Color(c.color), CircleShape)) },
                    ) { Text(c.name) }
                }
            }
        }
    }
}

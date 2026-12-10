package app.balancetracker.ui.categories

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.data.SeedCategories
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.TxType
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.BackTopBar
import app.balancetracker.ui.formatVnd
import app.balancetracker.ui.parseAmount

/** Add / rename / recolor / budget / reorder / archive categories. */
@Composable
fun CategoriesScreen(onBack: () -> Unit) {
    val vm = appViewModel { CategoriesViewModel(it) }
    val categories by vm.categories.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    // null = closed; Category(id = 0) = new
    var editing by remember { mutableStateOf<Category?>(null) }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.messageShown()
        }
    }

    Scaffold(
        topBar = { BackTopBar("Categories", onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                // the button's text is not exposed to accessibility / tests: label it
                modifier = Modifier.semantics { contentDescription = "Add category" },
                onClick = { editing = Category(name = "", type = TxType.EXPENSE, color = SeedCategories.palette.first(), sortOrder = 0) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Add category") },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 88.dp),
        ) {
            for (type in listOf(TxType.EXPENSE, TxType.INCOME)) {
                val list = categories.filter { it.type == type }.sortedWith(compareBy({ it.archived }, { it.sortOrder }, { it.name }))
                item(key = "h$type") {
                    Text(
                        if (type == TxType.INCOME) "Income" else "Spending",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                    )
                }
                items(list, key = { it.id }) { c ->
                    val active = list.filterNot { it.archived }
                    val pos = active.indexOf(c)
                    ListItem(
                        modifier = Modifier.clickable { editing = c },
                        leadingContent = { Box(Modifier.size(16.dp).background(Color(c.color), CircleShape)) },
                        supportingContent = {
                            when {
                                c.archived -> Text("Archived — hidden when adding", color = MaterialTheme.colorScheme.outline)
                                c.monthlyBudget != null -> Text("Budget ${formatVnd(c.monthlyBudget)} / month")
                                else -> Unit
                            }
                        },
                        trailingContent = {
                            if (!c.archived) {
                                Row {
                                    IconButton(enabled = pos > 0, onClick = { vm.move(c, -1) }) {
                                        Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move up")
                                    }
                                    IconButton(enabled = pos in 0 until active.lastIndex, onClick = { vm.move(c, +1) }) {
                                        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Move down")
                                    }
                                }
                            }
                        },
                    ) {
                        Text(c.name, color = if (c.archived) MaterialTheme.colorScheme.outline else Color.Unspecified)
                    }
                    HorizontalDivider()
                }
            }
        }
    }

    editing?.let { c ->
        CategoryDialog(
            original = c.takeIf { it.id != 0L },
            draft = c,
            onDismiss = { editing = null },
            onSave = { type, name, color, budget -> vm.save(c.takeIf { it.id != 0L }, type, name, color, budget) { editing = null } },
            onArchive = { vm.setArchived(c, !c.archived); editing = null },
            onDelete = { vm.delete(c) { editing = null } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryDialog(
    original: Category?,
    draft: Category,
    onDismiss: () -> Unit,
    onSave: (TxType, String, Long, Long?) -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
) {
    var type by remember { mutableStateOf(draft.type) }
    var name by remember { mutableStateOf(draft.name) }
    var color by remember { mutableLongStateOf(draft.color) }
    var budgetText by remember { mutableStateOf(draft.monthlyBudget?.toString() ?: "") }
    var confirmDelete by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (original == null) "New category" else "Edit category") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (original == null) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf(TxType.EXPENSE to "Spending", TxType.INCOME to "Income").forEachIndexed { i, (t, label) ->
                            SegmentedButton(
                                selected = type == t,
                                onClick = { type = t },
                                shape = SegmentedButtonDefaults.itemShape(index = i, count = 2),
                            ) { Text(label) }
                        }
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (type == TxType.EXPENSE) {
                    OutlinedTextField(
                        value = budgetText,
                        onValueChange = { v -> budgetText = v.filter(Char::isDigit).take(13) },
                        label = { Text("Monthly budget (optional)") },
                        supportingText = { Text(parseAmount(budgetText)?.let(::formatVnd) ?: "No budget") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text("Color", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SeedCategories.palette.forEach { p ->
                        Box(
                            Modifier
                                .size(32.dp)
                                .background(Color(p), CircleShape)
                                .then(
                                    if (p == color) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier,
                                )
                                .clickable { color = p },
                            contentAlignment = Alignment.Center,
                        ) {}
                    }
                }
                if (original != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onArchive) { Text(if (original.archived) "Unarchive" else "Archive") }
                        TextButton(onClick = { confirmDelete = true }) {
                            Text("Delete", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = { onSave(type, name, color, parseAmount(budgetText)) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete \"${draft.name}\"?") },
            text = { Text("Only possible when no transaction uses it. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

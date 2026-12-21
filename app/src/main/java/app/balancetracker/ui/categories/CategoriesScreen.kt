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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.R
import app.balancetracker.data.SeedCategories
import app.balancetracker.data.db.Category
import app.balancetracker.data.db.TxType
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.asString
import app.balancetracker.ui.components.AddFab
import app.balancetracker.ui.components.BackTopBar
import app.balancetracker.ui.components.ColorDot
import app.balancetracker.ui.components.ConfirmDeleteDialog
import app.balancetracker.ui.components.TxTypeSelector
import app.balancetracker.ui.formatVnd
import app.balancetracker.ui.parseAmount

/** Add / rename / recolor / budget / reorder / archive categories. */
@Composable
fun CategoriesScreen(onBack: () -> Unit) {
    val vm = appViewModel { CategoriesViewModel(it) }
    val categories by vm.categories.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val messageText = message?.asString()
    val snackbar = remember { SnackbarHostState() }
    // Saved as an id so the dialog survives rotation: null = closed, NEW_ID = new category.
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    val editing = when (val id = editingId) {
        null -> null
        NEW_ID -> newCategory
        else -> categories.firstOrNull { it.id == id }
    }

    LaunchedEffect(message) {
        messageText?.let {
            snackbar.showSnackbar(it)
            vm.messageShown()
        }
    }

    Scaffold(
        topBar = { BackTopBar(stringResource(R.string.categories_title), onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            val addCategory = stringResource(R.string.categories_add)
            AddFab(addCategory, onClick = { editingId = NEW_ID }, text = addCategory)
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 88.dp),
        ) {
            for (type in listOf(TxType.EXPENSE, TxType.INCOME)) {
                val list = categories.filter { it.type == type }.sortedWith(compareBy({ it.archived }, { it.sortOrder }, { it.name }))
                val active = list.filterNot { it.archived }
                item(key = "h$type") {
                    Text(
                        stringResource(if (type == TxType.INCOME) R.string.common_income else R.string.common_spending),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                    )
                }
                items(list, key = { it.id }) { c ->
                    val pos = active.indexOf(c)
                    ListItem(
                        modifier = Modifier.clickable { editingId = c.id },
                        leadingContent = { ColorDot(c.color, size = 16.dp) },
                        supportingContent = {
                            when {
                                c.archived -> Text(stringResource(R.string.categories_archived_hint), color = MaterialTheme.colorScheme.outline)
                                c.monthlyBudget != null -> Text(stringResource(R.string.categories_budget_per_month, formatVnd(c.monthlyBudget)))
                                else -> Unit
                            }
                        },
                        trailingContent = {
                            if (!c.archived) {
                                Row {
                                    IconButton(enabled = pos > 0, onClick = { vm.move(c, -1) }) {
                                        Icon(Icons.Filled.KeyboardArrowUp, contentDescription = stringResource(R.string.categories_move_up, c.name))
                                    }
                                    IconButton(enabled = pos in 0 until active.lastIndex, onClick = { vm.move(c, +1) }) {
                                        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(R.string.categories_move_down, c.name))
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

    if (editing != null) {
        val c = editing
        key(editingId) {
            CategoryDialog(
                original = c.takeIf { it.id != 0L },
                draft = c,
                onDismiss = { editingId = null },
                onSave = { type, name, color, budget -> vm.save(c.takeIf { it.id != 0L }, type, name, color, budget) { editingId = null } },
                onArchive = { vm.setArchived(c, !c.archived); editingId = null },
                onDelete = { vm.delete(c) { editingId = null } },
            )
        }
    }
}

private const val NEW_ID = 0L
private val newCategory = Category(name = "", type = TxType.EXPENSE, color = SeedCategories.palette.first(), sortOrder = 0)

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
    // Saved: typing survives rotation.
    var type by rememberSaveable { mutableStateOf(draft.type) }
    var name by rememberSaveable { mutableStateOf(draft.name) }
    var color by rememberSaveable { mutableLongStateOf(draft.color) }
    var budgetText by rememberSaveable { mutableStateOf(draft.monthlyBudget?.toString() ?: "") }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (original == null) R.string.categories_new else R.string.categories_edit)) },
        text = {
            // scrolls when the keyboard leaves the dialog little room
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (original == null) TxTypeSelector(type, onChange = { type = it })
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = { Text(stringResource(R.string.categories_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (type == TxType.EXPENSE) {
                    OutlinedTextField(
                        value = budgetText,
                        onValueChange = { v -> budgetText = v.filter(Char::isDigit).take(13) },
                        label = { Text(stringResource(R.string.categories_budget_label)) },
                        supportingText = { Text(parseAmount(budgetText)?.let(::formatVnd) ?: stringResource(R.string.categories_no_budget)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text(stringResource(R.string.categories_color), style = MaterialTheme.typography.labelLarge)
                // 48 dp touch targets (a 32 dp swatch inside), announced as "Color 3 of 12, selected".
                FlowRow(Modifier.selectableGroup()) {
                    SeedCategories.palette.forEachIndexed { i, p ->
                        val description = stringResource(R.string.categories_color_n, i + 1, SeedCategories.palette.size)
                        Box(
                            Modifier
                                .size(48.dp)
                                .selectable(selected = p == color, role = Role.RadioButton, onClick = { color = p })
                                .semantics { contentDescription = description },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .size(32.dp)
                                    .background(Color(p), CircleShape)
                                    .then(if (p == color) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier),
                            )
                        }
                    }
                }
                if (original != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onArchive) {
                            Text(stringResource(if (original.archived) R.string.common_unarchive else R.string.common_archive))
                        }
                        TextButton(onClick = { confirmDelete = true }) {
                            Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = { onSave(type, name, color, parseAmount(budgetText)) }) {
                Text(stringResource(R.string.common_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )

    if (confirmDelete) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.categories_delete_title, draft.name),
            text = stringResource(R.string.categories_delete_text),
            onDismiss = { confirmDelete = false },
            onConfirm = onDelete,
        )
    }
}

package com.lowdevco.fynzo.ui.categories

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lowdevco.fynzo.data.Category
import com.lowdevco.fynzo.data.CategoryDao
import com.lowdevco.fynzo.data.CategoryType
import com.lowdevco.fynzo.data.now
import com.lowdevco.fynzo.db
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class CategoriesViewModel(private val dao: CategoryDao) : ViewModel() {
    val categories = dao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun save(category: Category) = viewModelScope.launch { dao.upsert(category.copy(updatedAt = now())) }
    fun delete(id: String) = viewModelScope.launch { dao.delete(id) }

    companion object {
        val Factory = viewModelFactory { initializer { CategoriesViewModel(db.categories()) } }
    }
}

private val Palette = listOf(
    0xFF238636, 0xFF1F6FEB, 0xFF8957E5, 0xFFDB61A2,
    0xFFDA3633, 0xFFF0883E, 0xFFD29922, 0xFF6E7681,
).map { it.toInt() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoriesScreen(onBack: () -> Unit, vm: CategoriesViewModel = viewModel(factory = CategoriesViewModel.Factory)) {
    val categories by vm.categories.collectAsStateWithLifecycle()
    var type by rememberSaveable { mutableStateOf(CategoryType.EXPENSE) }
    var editing by remember { mutableStateOf<Category?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Categories") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { editing = Category(name = "", type = type, color = Palette.first()) }) {
                Icon(Icons.Filled.Add, contentDescription = "Add category")
            }
        },
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            item {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(type == CategoryType.EXPENSE, { type = CategoryType.EXPENSE }, label = { Text("Expense") })
                    FilterChip(type == CategoryType.INCOME, { type = CategoryType.INCOME }, label = { Text("Income") })
                }
            }
            items(categories.filter { it.type == type }, key = { it.id }) { category ->
                ListItem(
                    leadingContent = { ColorDot(category.color) },
                    headlineContent = { Text(category.name) },
                    modifier = Modifier.clickable { editing = category },
                )
            }
        }
    }

    editing?.let { category ->
        CategoryDialog(
            category = category,
            isNew = categories.none { it.id == category.id },
            onDismiss = { editing = null },
            onSave = { vm.save(it); editing = null },
            onDelete = { vm.delete(category.id); editing = null },
        )
    }
}

@Composable
fun ColorDot(color: Int, modifier: Modifier = Modifier) {
    Box(modifier.size(24.dp).clip(CircleShape).background(Color(color)))
}

@Composable
private fun CategoryDialog(
    category: Category,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (Category) -> Unit,
    onDelete: () -> Unit,
) {
    var name by remember { mutableStateOf(category.name) }
    var color by remember { mutableStateOf(category.color) }
    var confirmDelete by remember { mutableStateOf(false) }
    val typeLabel = if (category.type == CategoryType.EXPENSE) "expense" else "income"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "New $typeLabel category" else "Edit category") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Palette.forEachIndexed { i, c ->
                        ColorDot(
                            c,
                            Modifier
                                .size(36.dp)
                                .border(3.dp, if (c == color) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape)
                                .clickable(role = Role.RadioButton) { color = c }
                                .semantics { contentDescription = "Colour ${i + 1}"; selected = c == color },
                        )
                    }
                }
                if (!isNew) {
                    TextButton(onClick = { confirmDelete = true }) {
                        Text("Delete category", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onSave(category.copy(name = name.trim(), color = color)) },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${category.name}?") },
            text = { Text("Its transactions become uncategorised and its budgets are removed.") },
            confirmButton = {
                TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

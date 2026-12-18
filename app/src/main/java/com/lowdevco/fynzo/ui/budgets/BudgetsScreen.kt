package com.lowdevco.fynzo.ui.budgets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.combine
import com.lowdevco.fynzo.data.rolloverCarry
import com.lowdevco.fynzo.data.Settings
import com.lowdevco.fynzo.FynzoApp
import androidx.compose.material3.Switch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lowdevco.fynzo.data.Budget
import com.lowdevco.fynzo.data.BudgetRow
import com.lowdevco.fynzo.data.Category
import com.lowdevco.fynzo.data.CategoryType
import com.lowdevco.fynzo.data.FynzoDatabase
import com.lowdevco.fynzo.data.amountInputText
import com.lowdevco.fynzo.data.formatAmount
import com.lowdevco.fynzo.data.parseAmount
import com.lowdevco.fynzo.db
import com.lowdevco.fynzo.ui.appCurrency
import com.lowdevco.fynzo.ui.DropdownField
import com.lowdevco.fynzo.ui.MonthFormat
import com.lowdevco.fynzo.ui.MonthSwitcher
import com.lowdevco.fynzo.ui.categories.ColorDot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.YearMonth


/** Budgets store their month as "yyyy-MM", which is exactly YearMonth.toString(). */
private fun YearMonth.key() = toString()

@OptIn(ExperimentalCoroutinesApi::class)
class BudgetsViewModel(private val db: FynzoDatabase, private val settings: Settings) : ViewModel() {
    val month = MutableStateFlow(YearMonth.now())

    val rows = month
        .flatMapLatest { m -> db.budgets().observe(m.key(), m.atDay(1).toEpochDay(), m.atEndOfMonth().toEpochDay()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val categories = db.categories().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val rollover = settings.rollover.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    /** Unused amounts from last month per category; empty when rollover is off. */
    val carry = combine(month, settings.rollover, ::Pair)
        .flatMapLatest { (m, on) ->
            val prev = m.minusMonths(1)
            if (!on) flowOf(emptyMap())
            else db.budgets().observe(prev.key(), prev.atDay(1).toEpochDay(), prev.atEndOfMonth().toEpochDay()).map(::rolloverCarry)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    fun setRollover(on: Boolean) = viewModelScope.launch { settings.setRollover(on) }
    fun save(budget: Budget) = viewModelScope.launch { db.budgets().save(budget) }
    fun delete(id: String) = viewModelScope.launch { db.budgets().softDelete(id) }
    fun copyFromLastMonth() = viewModelScope.launch {
        db.budgets().copyMonth(month.value.minusMonths(1).key(), month.value.key())
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { (this[APPLICATION_KEY] as FynzoApp).let { BudgetsViewModel(it.db, it.settings) } }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BudgetsScreen(vm: BudgetsViewModel = viewModel(factory = BudgetsViewModel.Factory)) {
    val rows by vm.rows.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val month by vm.month.collectAsStateWithLifecycle()
    val rollover by vm.rollover.collectAsStateWithLifecycle()
    val carry by vm.carry.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Budget?>(null) }
    // Expense categories that don't have a budget this month yet.
    val free = categories.filter { c -> c.type == CategoryType.EXPENSE && rows.none { it.budget.categoryId == c.id } }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Budgets") }) },
        floatingActionButton = {
            if (free.isNotEmpty()) {
                FloatingActionButton(onClick = {
                    editing = Budget(categoryId = free.first().id, amount = 0, month = month.key())
                }) { Icon(Icons.Filled.Add, contentDescription = "Add budget") }
            }
        },
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            item { MonthSwitcher(month) { vm.month.value = it } }
            item {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Carry over unused budget", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "What you didn't spend last month is added to this month's limit.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = rollover, onCheckedChange = vm::setRollover)
                }
            }
            if (rows.isEmpty()) {
                item {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("No budgets for ${month.format(MonthFormat)}. Tap + to set a monthly limit for a category.")
                        OutlinedButton(onClick = vm::copyFromLastMonth) { Text("Copy last month's budgets") }
                    }
                }
            } else if (rows.size > 1) {
                item {
                    BudgetCard(
                        name = "All budgets",
                        color = null,
                        spent = rows.sumOf { it.spent },
                        limit = rows.sumOf { it.budget.amount + (carry[it.budget.categoryId] ?: 0) },
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            items(rows, key = { it.budget.id }) { row ->
                BudgetCard(
                    name = row.categoryName,
                    color = row.categoryColor,
                    spent = row.spent,
                    limit = row.budget.amount + (carry[row.budget.categoryId] ?: 0),
                    carried = carry[row.budget.categoryId] ?: 0,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).clickable { editing = row.budget },
                )
            }
        }
    }

    editing?.let { budget ->
        BudgetDialog(
            budget = budget,
            existing = rows.find { it.budget.id == budget.id },
            choices = free,
            onDismiss = { editing = null },
            onSave = { vm.save(it); editing = null },
            onDelete = { vm.delete(budget.id); editing = null },
        )
    }
}

@Composable
private fun BudgetCard(name: String, color: Int?, spent: Long, limit: Long, modifier: Modifier = Modifier, carried: Long = 0) {
    val over = spent > limit
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (color != null) {
                    ColorDot(color, Modifier.size(12.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text("${formatAmount(spent, appCurrency)} of ${formatAmount(limit, appCurrency)}", style = MaterialTheme.typography.bodyMedium)
            }
            LinearProgressIndicator(
                progress = { if (limit <= 0) 1f else (spent.toFloat() / limit).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
            // Over budget is said in words too, not only by the red bar.
            Text(
                (if (over) "${formatAmount(spent - limit, appCurrency)} over budget" else "${formatAmount(limit - spent, appCurrency)} left") +
                    (if (carried > 0) " · includes ${formatAmount(carried, appCurrency)} carried over" else ""),
                style = MaterialTheme.typography.bodySmall,
                color = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BudgetDialog(
    budget: Budget,
    existing: BudgetRow?,
    choices: List<Category>,
    onDismiss: () -> Unit,
    onSave: (Budget) -> Unit,
    onDelete: () -> Unit,
) {
    var categoryId by remember { mutableStateOf(budget.categoryId) }
    val cur = appCurrency
    var amountText by remember { mutableStateOf(if (existing == null) "" else amountInputText(budget.amount, cur)) }
    val amount = parseAmount(amountText, appCurrency)?.takeIf { it > 0 }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "New budget" else "${existing.categoryName} budget") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // The category is fixed once set; delete and re-add to budget a different one.
                if (existing == null) {
                    DropdownField(
                        label = "Category",
                        options = choices,
                        selected = choices.find { it.id == categoryId },
                        optionLabel = { it?.name ?: "Choose category" },
                        onSelect = { if (it != null) categoryId = it.id },
                    )
                }
                OutlinedTextField(
                    amountText, { amountText = it },
                    label = { Text("Monthly limit") },
                    isError = amountText.isNotBlank() && amount == null,
                    supportingText = if (amountText.isNotBlank() && amount == null) ({ Text("Enter an amount above 0, max 2 decimals") }) else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                if (existing != null) {
                    TextButton(onClick = onDelete) { Text("Delete budget", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = amount != null, onClick = { onSave(budget.copy(categoryId = categoryId, amount = amount!!)) }) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

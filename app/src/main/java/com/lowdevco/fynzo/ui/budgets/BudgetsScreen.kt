package com.lowdevco.fynzo.ui.budgets

import com.lowdevco.fynzo.withDockSpace
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import kotlin.math.roundToInt
import com.lowdevco.fynzo.ui.PageHeader
import com.lowdevco.fynzo.ui.EmptyPanel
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
import com.lowdevco.fynzo.ui.categories.CategoryBadge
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
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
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
    val askNotifications = com.lowdevco.fynzo.ui.rememberAskNotifications()
    var viewing by remember { mutableStateOf<BudgetRow?>(null) }
    var editing by remember { mutableStateOf<Budget?>(null) }
    var deletingBudget by remember { mutableStateOf<BudgetRow?>(null) }
    // Expense categories that don't have a budget this month yet.
    val free = categories.filter { c -> c.type == CategoryType.EXPENSE && rows.orEmpty().none { it.budget.categoryId == c.id } }

    // Wait for this month's rows: before they load every category looks free and Save would overwrite a budget.
    val add = if (rows == null || free.isEmpty()) null else ({ editing = Budget(categoryId = free.first().id, amount = 0, month = month.key()) })

    Scaffold(
        topBar = { PageHeader("Budgets", action = "New budget",
            onAction = add) },
    ) { padding ->
        LazyColumn(contentPadding = padding.withDockSpace(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { MonthSwitcher(month) { vm.month.value = it } }
            val loadedRows = rows
            if (!loadedRows.isNullOrEmpty()) {
                item {
                    val totalSpent = loadedRows.sumOf { it.spent }
                    val totalLimit = loadedRows.sumOf { it.budget.amount + (carry[it.budget.categoryId] ?: 0) }
                    BudgetHeroCard(totalSpent, totalLimit)
                }
            }
            item {
                Box(Modifier.padding(horizontal = 16.dp)) {
                    com.lowdevco.fynzo.ui.InsetGroup {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Carry over unused budget", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Unused amount from last month adds to this month's limit.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Switch(checked = rollover, onCheckedChange = vm::setRollover)
                        }
                    }
                }
            }
            when {
                loadedRows == null -> item { com.lowdevco.fynzo.ui.LoadingPanel() }
                loadedRows.isEmpty() -> {
                    item {
                        EmptyPanel("No budgets for ${month.format(MonthFormat)}",
                            "Set a monthly limit for a category and see what is left as you spend.", com.lowdevco.fynzo.R.drawable.ic_budgets,
                            if (add != null) "Set a budget" else null, add ?: {})
                        FilledTonalButton(
                            onClick = vm::copyFromLastMonth,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Text("Copy last month's budgets")
                        }
                    }
                }
                else -> {
                    item {
                        Box(Modifier.padding(horizontal = 16.dp)) {
                            com.lowdevco.fynzo.ui.InsetGroup("Category limits") {
                                loadedRows.forEachIndexed { idx, row ->
                                    if (idx > 0) com.lowdevco.fynzo.ui.InsetDivider()
                                    BudgetRowItem(
                                        row = row,
                                        spent = row.spent,
                                        limit = row.budget.amount + (carry[row.budget.categoryId] ?: 0),
                                        carried = carry[row.budget.categoryId] ?: 0,
                                        modifier = Modifier.clickable { viewing = row },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    viewing?.let { row ->
        val limit = row.budget.amount + (carry[row.budget.categoryId] ?: 0)
        val carried = carry[row.budget.categoryId] ?: 0
        val over = row.spent > limit
        val cur = appCurrency
        com.lowdevco.fynzo.ui.FynzoDetailSheet(
            title = "${row.categoryName} budget",
            heroValue = "${formatAmount(row.spent, cur)} / ${formatAmount(limit, cur)}",
            heroSubtitle = if (over) "${formatAmount(row.spent - limit, cur)} over budget" else "${formatAmount(limit - row.spent, cur)} remaining",
            heroColor = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            badge = if (over) "Over budget" else "On track",
            icon = { CategoryBadge(row.categoryColor, row.categoryIcon, row.budget.categoryId, 56.dp) },
            badgeColor = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            details = listOf(
                "Category" to row.categoryName,
                "Month" to month.format(MonthFormat),
                "Base limit" to formatAmount(row.budget.amount, cur),
                "Carried over" to (if (carried > 0) formatAmount(carried, cur) else ""),
                "Spent" to formatAmount(row.spent, cur),
            ),
            onDismiss = { viewing = null },
            onEdit = { viewing = null; editing = row.budget },
            onDelete = { viewing = null; deletingBudget = row },
        )
    }

    deletingBudget?.let { row ->
        com.lowdevco.fynzo.ui.FynzoDeleteDialog(
            title = "Delete budget?",
            message = "Remove the monthly limit for ${row.categoryName}?",
            onDismiss = { deletingBudget = null },
            onConfirm = { vm.delete(row.budget.id); deletingBudget = null },
        )
    }

    editing?.let { budget ->
        BudgetDialog(
            budget = budget,
            existing = rows.orEmpty().find { it.budget.id == budget.id },
            choices = free,
            onDismiss = { editing = null },
            onSave = { vm.save(it); askNotifications(); editing = null },
            onDelete = { vm.delete(budget.id); editing = null },
        )
    }
}

@Composable
private fun BudgetHeroCard(spent: Long, limit: Long) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val gradient = if (dark) listOf(Color(0xFF165632), Color(0xFF01371F))
    else listOf(Color(0xFFE6F8EF), Color(0xFFD2F9E0))
    val ratio = if (limit <= 0) 1f else (spent.toFloat() / limit).coerceIn(0f, 1f)
    val pct = (ratio * 100).roundToInt()
    val over = spent > limit
    val ringColor = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)

    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(gradient))
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(86.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = 9.dp.toPx()
                    drawArc(trackColor, 0f, 360f, false, style = Stroke(stroke))
                    drawArc(ringColor, -90f, ratio * 360f, false, style = Stroke(stroke, cap = StrokeCap.Round))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$pct%", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"))
                    Text("used", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Monthly allowance", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f))
                Text(
                    "${formatAmount(spent, appCurrency)} / ${formatAmount(limit, appCurrency)}",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                )
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f),
                ) {
                    Text(
                        if (over) "${formatAmount(spent - limit, appCurrency)} over" else "${formatAmount(limit - spent, appCurrency)} remaining",
                        Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun BudgetRowItem(row: BudgetRow, spent: Long, limit: Long, modifier: Modifier = Modifier, carried: Long = 0) {
    val over = spent > limit
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CategoryBadge(row.categoryColor, row.categoryIcon, row.budget.categoryId, 32.dp)
            Spacer(Modifier.width(10.dp))
            Text(row.categoryName, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(
                "${formatAmount(spent, appCurrency)} / ${formatAmount(limit, appCurrency)}",
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            )
        }
        LinearProgressIndicator(
            progress = { if (limit <= 0) 1f else (spent.toFloat() / limit).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
            color = if (over) colors.error else colors.primary,
            trackColor = colors.onSurface.copy(alpha = 0.08f),
        )
        Text(
            (if (over) "${formatAmount(spent - limit, appCurrency)} over budget" else "${formatAmount(limit - spent, appCurrency)} left") +
                (if (carried > 0) " · +${formatAmount(carried, appCurrency)} carried" else ""),
            style = MaterialTheme.typography.bodySmall,
            color = if (over) colors.error else colors.onSurfaceVariant,
        )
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
    var confirmDelete by remember { mutableStateOf(false) }

    com.lowdevco.fynzo.ui.FynzoFormDialog(
        title = if (existing == null) "New budget" else "${existing.categoryName} budget",
        confirmLabel = "Save",
        confirmEnabled = amount != null && (existing != null || choices.any { it.id == categoryId }),
        onDismiss = onDismiss,
        onConfirm = { onSave(budget.copy(categoryId = categoryId, amount = amount!!)) },
        onDelete = if (existing != null) ({ confirmDelete = true }) else null,
    ) {
        if (existing == null) {
            DropdownField(
                label = "Category",
                options = choices,
                selected = choices.find { it.id == categoryId },
                optionLabel = { it?.name ?: "Choose category" },
                onSelect = { if (it != null) categoryId = it.id },
                optionIcon = { CategoryBadge(it) },
            )
        }
        OutlinedTextField(
            amountText, { amountText = it },
            label = { Text("Monthly limit") },
            isError = amountText.isNotBlank() && amount == null,
            supportingText = if (amountText.isNotBlank() && amount == null) ({ Text("Enter an amount above 0, max 2 decimals") }) else null,
            singleLine = true,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
    }

    if (confirmDelete) {
        com.lowdevco.fynzo.ui.FynzoDeleteDialog(
            title = "Delete budget?",
            message = "Remove the monthly limit for ${existing?.categoryName ?: "this category"}?",
            onDismiss = { confirmDelete = false },
            onConfirm = onDelete,
        )
    }
}

package com.lowdevco.fynzo.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import com.lowdevco.fynzo.ui.Segments
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import com.lowdevco.fynzo.ui.PageHeader
import com.lowdevco.fynzo.ui.PageColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lowdevco.fynzo.data.FynzoDatabase
import com.lowdevco.fynzo.data.TxnRow
import com.lowdevco.fynzo.data.formatAmount
import com.lowdevco.fynzo.db
import com.lowdevco.fynzo.ui.DayFormat
import com.lowdevco.fynzo.ui.MonthFormat
import com.lowdevco.fynzo.ui.appCurrency
import com.lowdevco.fynzo.ui.categories.CategoryBadge
import com.lowdevco.fynzo.ui.dashboard.IncomeExpenseChart
import com.lowdevco.fynzo.ui.dashboard.MonthTotal
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import com.lowdevco.fynzo.ui.dashboard.monthlyTotals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.YearMonth

/** A month, or a whole year when [month] is null. */
data class Period(val year: Int, val month: Int?) {
    val from: LocalDate get() = if (month == null) LocalDate.of(year, 1, 1) else LocalDate.of(year, month, 1)
    val to: LocalDate get() = if (month == null) LocalDate.of(year, 12, 31) else YearMonth.of(year, month).atEndOfMonth()
    fun shift(by: Int) = if (month == null) copy(year = year + by) else YearMonth.of(year, month).plusMonths(by.toLong()).let { Period(it.year, it.monthValue) }
    val label: String get() = if (month == null) "$year" else YearMonth.of(year, month).format(MonthFormat)
}

@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModel(private val db: FynzoDatabase) : ViewModel() {
    val period = MutableStateFlow(LocalDate.now().let { Period(it.year, it.monthValue) })
    val rows = period.flatMapLatest { db.txns().observe(it.from.toEpochDay(), it.to.toEpochDay(), null, null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    /** The chart's months: the whole year, or the 6 months up to the chosen month. */
    val chartMonths = period.map { p ->
        if (p.month == null) (1..12).map { YearMonth.of(p.year, it) }
        else (5 downTo 0).map { YearMonth.of(p.year, p.month).minusMonths(it.toLong()) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val chart = chartMonths.flatMapLatest { months ->
        if (months.isEmpty()) flowOf(emptyList())
        else db.txns().observe(months.first().atDay(1).toEpochDay(), months.last().atEndOfMonth().toEpochDay(), null, null)
            .map { monthlyTotals(it, months) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    companion object {
        val Factory = viewModelFactory { initializer { StatsViewModel(db) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(onBack: () -> Unit, month: String? = null, vm: StatsViewModel = viewModel(factory = StatsViewModel.Factory)) {
    val period by vm.period.collectAsStateWithLifecycle()
    val rows by vm.rows.collectAsStateWithLifecycle()
    val chart by vm.chart.collectAsStateWithLifecycle()
    // Opened from a month on the Home chart: start there, once.
    var startHandled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(month) {
        if (!startHandled && month != null) {
            YearMonth.parse(month).let { vm.period.value = Period(it.year, it.monthValue) }
        }
        startHandled = true
    }
    val today = LocalDate.now()
    // Days that have passed in the period, so "per day" isn't diluted by days still to come.
    val days = when {
        today < period.from -> 0
        today > period.to -> (period.to.toEpochDay() - period.from.toEpochDay() + 1).toInt()
        else -> (today.toEpochDay() - period.from.toEpochDay() + 1).toInt()
    }
    val s = periodStats(rows, days)
    val cur = appCurrency

    Scaffold(
        topBar = { PageHeader("Stats", onBack) },
    ) { padding ->
        PageColumn(padding) {
            Segments(listOf("Month", "Year"), if (period.month == null) 1 else 0) {
                vm.period.value = Period(period.year, if (it == 1) null else if (period.year == today.year) today.monthValue else 12)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { vm.period.value = period.shift(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous") }
                Text(period.label, Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { vm.period.value = period.shift(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next") }
            }

            // 3 Apple KPI Tiles
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KpiTile("Savings", s.savingsRate?.let { "$it%" } ?: "—", MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                KpiTile("Daily avg", formatAmount(s.perDay, cur), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                KpiTile(
                    if (s.net >= 0) "Net saved" else "Overspent",
                    formatAmount(kotlin.math.abs(s.net), cur),
                    if (s.net >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    Modifier.weight(1f),
                )
            }

            Section("Income vs expenses") {
                val selected = period.month?.let { m -> chart.indexOfFirst { it.month == YearMonth.of(period.year, m) } } ?: -1
                IncomeExpenseChart(
                    chart,
                    selected = selected,
                    onSelect = { i -> chart.getOrNull(i)?.month?.let { vm.period.value = Period(it.year, it.monthValue) } },
                    height = 200.dp,
                )
                Text("Tap a month to see its details.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Section("Summary") {
                Line("Income", formatAmount(s.income, cur))
                Line("Spent", formatAmount(s.expense, cur))
                Line(if (s.net >= 0) "Saved" else "Overspent", formatAmount(kotlin.math.abs(s.net), cur))
                Line("Savings rate", s.savingsRate?.let { "$it% of income" } ?: "No income yet")
                Line("Average spend per day", formatAmount(s.perDay, cur))
                Text(
                    "Transfers (savings jars, FDs, card payments) are not counted as income or spending.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (period.month == null) {
                Section("Month by month") {
                    val months = (1..12).map { YearMonth.of(period.year, it) }
                    monthlyTotals(rows, months).filter { it.income > 0 || it.expense > 0 }.forEach { m: MonthTotal ->
                        Line(
                            m.month.format(java.time.format.DateTimeFormatter.ofPattern("MMMM")),
                            "+${formatAmount(m.income, cur)}  −${formatAmount(m.expense, cur)}",
                        )
                    }
                }
            }

            if (s.categories.isNotEmpty()) {
                Section("Where the money went") {
                    val top = s.categories.first().total.coerceAtLeast(1)
                    s.categories.forEach { c ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CategoryBadge(c.color, c.icon, c.id, 30.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("${c.name} · ${c.count}×", Modifier.weight(1f))
                                Text("${formatAmount(c.total, cur)} · ${c.total * 100 / s.expense.coerceAtLeast(1)}%")
                            }
                            Box(
                                Modifier.fillMaxWidth(c.total.toFloat() / top).height(8.dp).clip(RoundedCornerShape(4.dp))
                                    .background(com.lowdevco.fynzo.ui.categories.categoryTint(c.color)),
                            )
                        }
                    }
                }
                Section("Spent from") { s.accounts.forEach { (name, total) -> Line(name, formatAmount(total, cur)) } }
                Section("Biggest expenses") { s.biggest.forEach { BigRow(it) } }
            } else {
                Text("No spending in ${period.label}.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun KpiTile(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    androidx.compose.material3.Surface(
        modifier,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = com.lowdevco.fynzo.ui.fynzoCardBorder(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                value,
                style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                color = color,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    androidx.compose.material3.Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = com.lowdevco.fynzo.ui.fynzoCardBorder(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"))
    }
}

@Composable
private fun BigRow(row: TxnRow) {
    val t = row.txn
    Line(
        "${row.categoryName ?: "Uncategorised"}${t.note.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()} · ${LocalDate.ofEpochDay(t.date).format(DayFormat)}",
        formatAmount(t.amount, row.currency),
    )
}

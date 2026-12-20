package com.lowdevco.fynzo.ui.dashboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lowdevco.fynzo.data.FynzoDatabase
import com.lowdevco.fynzo.data.formatAmount
import com.lowdevco.fynzo.data.cappedByLoans
import com.lowdevco.fynzo.db
import com.lowdevco.fynzo.withDockSpace
import com.lowdevco.fynzo.FynzoApp
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import kotlinx.coroutines.launch
import com.lowdevco.fynzo.data.isEveryday
import com.lowdevco.fynzo.ui.appCurrency
import com.lowdevco.fynzo.ui.upcoming.UpcomingInputs
import com.lowdevco.fynzo.ui.upcoming.UpcomingRow
import com.lowdevco.fynzo.ui.upcoming.UpcomingViewModel
import androidx.compose.material3.TextButton
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

private const val MONTHS = 6
private val ShortMonth = DateTimeFormatter.ofPattern("MMM")
private val LongMonth = DateTimeFormatter.ofPattern("MMMM yyyy")
private val DayMonth = DateTimeFormatter.ofPattern("d MMM")

private fun monthsUpTo(month: YearMonth) = (MONTHS - 1 downTo 0).map { month.minusMonths(it.toLong()) }

/** Today, kept inside [month] so figures never mix a new day with last month's rows. */
private fun todayIn(month: YearMonth) = LocalDate.now().let { if (YearMonth.from(it) == month) it else month.atEndOfMonth() }

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class DashboardViewModel(db: FynzoDatabase) : ViewModel() {
    // Re-checked every minute so a screen left open over midnight on the 1st moves to the new month.
    private val month = flow { while (true) { emit(YearMonth.now()); delay(60_000) } }.distinctUntilChanged()

    // Spendable money only: savings jars and FDs are set aside (they count in Net worth).
    val totalBalance = db.accounts().observeWithBalance().map { list -> list.filter { it.account.type.isEveryday }.sumOf { it.balance } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    private val monthRows = month.flatMapLatest { m ->
        db.txns().observe(monthsUpTo(m).first().atDay(1).toEpochDay(), m.atEndOfMonth().toEpochDay(), null, null).map { m to it }
    }
    private val rows = monthRows.map { it.second }
    val monthly = monthRows.map { (m, r) -> monthlyTotals(r, monthsUpTo(m)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), monthlyTotals(emptyList(), monthsUpTo(YearMonth.now())))
    val activity = rows.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val recent = db.txns().observeRecent().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val changes = monthRows.map { (m, r) -> spendingChanges(r, todayIn(m)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null to emptyList())
    val forecast = combine(db.accounts().observeWithBalance(), monthRows, db.subscriptions().observeAll()) { accounts, (m, r), recurring ->
        val live = accounts.filter { it.account.type.isEveryday }
        // Only entries paid from a live everyday account move this balance.
        val affecting = recurring.cappedByLoans(accounts).filter { s -> live.any { it.account.id == s.accountId } }
        forecastMonthEnd(live.sumOf { it.balance }, r, affecting, todayIn(m))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    companion object {
        val Factory = viewModelFactory { initializer { DashboardViewModel(db) } }
    }
}

/** Categorical slots 1 and 2 (blue, orange): colour-blind safe, separate steps for dark mode. */
private data class ChartColors(val income: Color, val expense: Color, val baseline: Color, val selection: Color)

@Composable
private fun chartColors() = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) {
    ChartColors(Color(0xFF54DA8A), Color(0xFFE76624), Color(0xFF474747), Color(0x14FFFFFF))
} else {
    ChartColors(Color(0xFF00964A), Color(0xFFF47230), Color(0xFFC2C2C2), Color(0x0F000000))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    onOpen: (String) -> Unit = {},
    upcomingVm: UpcomingViewModel = viewModel(factory = UpcomingViewModel.Factory),
    vm: DashboardViewModel = viewModel(factory = DashboardViewModel.Factory)) {
    val balance by vm.totalBalance.collectAsStateWithLifecycle()
    val monthly by vm.monthly.collectAsStateWithLifecycle()
    val activity by vm.activity.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val changes by vm.changes.collectAsStateWithLifecycle()
    val forecast by vm.forecast.collectAsStateWithLifecycle()
    val upcomingInputs by upcomingVm.inputs.collectAsStateWithLifecycle()
    val app = LocalContext.current.applicationContext as FynzoApp
    val update by app.settings.availableUpdate.collectAsStateWithLifecycle(null)
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val now = monthly.last()
    var hideAmounts by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }

    Scaffold(
        topBar = { com.lowdevco.fynzo.ui.PageHeader("Fynzo") },
    ) { padding ->
        Column(
            Modifier.padding(top = padding.calculateTopPadding())
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = padding.withDockSpace().calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            update?.let { u ->
                com.lowdevco.fynzo.ui.Panel {
                    Column {
                        Text("Fynzo ${u.tag} is available", style = MaterialTheme.typography.titleMedium)
                        Text("Download it and tap Install. Your data stays.", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row {
                            TextButton(onClick = {
                                // Only https links from the release check; a bad URL must not crash the dashboard.
                                if (u.url.startsWith("https://")) runCatching { uriHandler.openUri(u.url) }
                            }) { Text("Download") }
                            TextButton(onClick = { scope.launch { app.settings.dismissUpdate(u.tag) } }) { Text("Not now") }
                        }
                    }
                }
            }
            androidx.compose.runtime.CompositionLocalProvider(LocalHideAmounts provides hideAmounts) {
                BalancePanel(balance, now, accounts = { onOpen("accounts") }, onToggleHidden = { hideAmounts = !hideAmounts })
                SpendingPanel(activity, monthly, onOpen)
                RecentActivity(recent) { onOpen("transactions") }
                ComingUpCard(upcomingInputs, onOpen)
                InsightsCard(forecast, changes)
            androidx.compose.material3.Surface(
                onClick = { onOpen("stats") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = com.lowdevco.fynzo.ui.fynzoCardBorder(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Income vs expenses", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Text("Details ›", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                    IncomeExpenseChart(monthly, selected = monthly.lastIndex, onSelect = { onOpen("stats?month=${monthly[it].month}") })
                }
            }
            }
        }
    }
}

/** Grouped income/expense bars per month. Tapping a month calls [onSelect] with its index. */
@Composable
fun IncomeExpenseChart(data: List<MonthTotal>, selected: Int, onSelect: (Int) -> Unit, height: Dp = 160.dp) {
    val money = amountText
    if (data.isEmpty()) return
    val colors = chartColors()
    val pick = data.getOrNull(selected)

    // Legend: two series, so identity never relies on colour alone.
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        LegendKey(colors.income, "Income")
        LegendKey(colors.expense, "Expenses")
    }
    val cur = appCurrency // read here: the semantics block below is not composable
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(height)
            .semantics {
                contentDescription = "Income and expenses by month. " + data.joinToString(". ") {
                    "${it.month.format(LongMonth)}: income ${money(it.income, cur)}, expenses ${money(it.expense, cur)}"
                }
            }
            .pointerInput(data.size, onSelect) {
                detectTapGestures { onSelect((it.x / (size.width / data.size)).toInt().coerceIn(0, data.lastIndex)) }
            },
    ) {
        val max = data.maxOf { maxOf(it.income, it.expense) }.coerceAtLeast(1)
        val group = size.width / data.size
        val gap = 2.dp.toPx()
        val barW = minOf(group * 0.3f, 20.dp.toPx())
        val radius = CornerRadius(4.dp.toPx())
        data.forEachIndexed { i, m ->
            val cx = group * (i + 0.5f)
            if (i == selected) drawRect(colors.selection, Offset(group * i, 0f), Size(group, size.height))
            fun bar(value: Long, left: Float, color: Color) {
                if (value <= 0) return
                val h = maxOf(value.toFloat() / max * size.height, 2.dp.toPx()) // tiny values stay visible
                val rect = Rect(left, size.height - h, left + barW, size.height)
                drawPath(Path().apply { addRoundRect(RoundRect(rect, topLeft = radius, topRight = radius)) }, color)
            }
            bar(m.income, cx - gap / 2 - barW, colors.income)
            bar(m.expense, cx + gap / 2, colors.expense)
        }
        drawLine(colors.baseline, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
    }
    Row(Modifier.fillMaxWidth()) {
        data.forEachIndexed { i, m ->
            Text(
                m.month.format(ShortMonth),
                Modifier.weight(1f),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (i == selected) FontWeight.Bold else FontWeight.Normal,
                color = if (i == selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    // The selected month's exact numbers.
    if (pick != null) {
        Text(
            "${pick.month.format(LongMonth)}: income ${money(pick.income, appCurrency)} · expenses ${money(pick.expense, appCurrency)}",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun LegendKey(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).clip(RoundedCornerShape(2.dp)).background(color))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun InsightsCard(forecast: Forecast?, changes: Pair<SpendChange?, List<SpendChange>>) {
    val money = amountText
    val (total, categories) = changes
    if (forecast == null && total == null && categories.isEmpty()) return
    val cur = appCurrency
    fun pct(c: SpendChange) = if (c.percent >= 0) "up ${c.percent}%" else "down ${-c.percent}%"
    androidx.compose.material3.Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = com.lowdevco.fynzo.ui.fynzoCardBorder(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Insights", style = MaterialTheme.typography.titleMedium)
            forecast?.let { f ->
                Text("Expected balance on ${f.monthEnd.format(DayMonth)}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(money(f.balance, cur), style = MaterialTheme.typography.titleLarge)
                Text(
                    buildList {
                        add("At ${money(f.dailySpend, cur)} a day like so far this month")
                        if (f.incomeDue > 0) add("plus ${money(f.incomeDue, cur)} income due")
                        if (f.billsDue > 0) add("minus ${money(f.billsDue, cur)} bills and EMIs due")
                    }.joinToString(", ") + ".",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            total?.let {
                Text("Spending is ${pct(it)} vs the same days last month (${money(it.now, cur)} vs ${money(it.before, cur)}).")
            }
            categories.forEach {
                Text("${it.name} is ${pct(it)} (${money(it.now, cur)} vs ${money(it.before, cur)}).")
            }
        }
    }
}

/** The next week's bills, income, EMIs and other due dates, with links to the full pages. */
@Composable
private fun ComingUpCard(inputs: UpcomingInputs, onOpen: (String) -> Unit) {
    val money = amountText
    val cur = appCurrency
    val items = inputs.build({ money(it, cur) }, LocalDate.now().toEpochDay() + 7)
    androidx.compose.material3.Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = com.lowdevco.fynzo.ui.fynzoCardBorder(),
    ) {
        Column(Modifier.padding(top = 16.dp, bottom = 4.dp)) {
            Text("Coming up this week", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleMedium)
            if (items.isEmpty()) Text("Nothing due in the next 7 days.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            items.take(3).forEach { UpcomingRow(it) }
            Row(Modifier.padding(horizontal = 8.dp)) {
                TextButton(onClick = { onOpen("upcoming") }) { Text(if (items.size > 3) "See all ${items.size}" else "See upcoming") }
                TextButton(onClick = { onOpen("stats") }) { Text("Stats") }
            }
        }
    }
}

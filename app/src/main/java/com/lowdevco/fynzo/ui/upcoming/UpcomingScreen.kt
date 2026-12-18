package com.lowdevco.fynzo.ui.upcoming

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lowdevco.fynzo.data.FynzoDatabase
import com.lowdevco.fynzo.data.Upcoming
import com.lowdevco.fynzo.data.dueLabel
import com.lowdevco.fynzo.data.formatAmount
import com.lowdevco.fynzo.data.isEveryday
import com.lowdevco.fynzo.data.upcomingItems
import com.lowdevco.fynzo.db
import com.lowdevco.fynzo.ui.DayFormat
import com.lowdevco.fynzo.ui.appCurrency
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

/** The raw inputs; items are built in the UI so amounts use the chosen currency. */
data class UpcomingInputs(
    val balance: Long = 0,
    val build: ((Long) -> String, Long) -> List<Upcoming> = { _, _ -> emptyList() },
)

class UpcomingViewModel(db: FynzoDatabase) : ViewModel() {
    val days = MutableStateFlow(30)
    val inputs = combine(
        db.subscriptions().observeAll(), db.accounts().observeWithBalance(), db.debts().observeAll(), db.txns().observeFdFlows(),
    ) { recurring, accounts, debts, fdFlows ->
        UpcomingInputs(
            balance = accounts.filter { it.account.type.isEveryday }.sumOf { it.balance },
            build = { money, until -> upcomingItems(LocalDate.now().toEpochDay(), until, recurring, accounts, debts, fdFlows, money) },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UpcomingInputs())

    companion object {
        val Factory = viewModelFactory { initializer { UpcomingViewModel(db) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpcomingScreen(onBack: () -> Unit, vm: UpcomingViewModel = viewModel(factory = UpcomingViewModel.Factory)) {
    val inputs by vm.inputs.collectAsStateWithLifecycle()
    val days by vm.days.collectAsStateWithLifecycle()
    val cur = appCurrency
    val today = LocalDate.now().toEpochDay()
    val items = inputs.build({ formatAmount(it, cur) }, today + days)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Upcoming") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            item {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(7 to "7 days", 30 to "30 days", 90 to "90 days").forEach { (d, label) ->
                        FilterChip(days == d, { vm.days.value = d }, label = { Text(label) })
                    }
                }
            }
            item {
                Card(Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row {
                            Text("Coming in", Modifier.weight(1f))
                            Text(formatAmount(items.filter { it.amount > 0 }.sumOf { it.amount }, cur))
                        }
                        Row {
                            Text("Going out", Modifier.weight(1f))
                            Text(formatAmount(-items.filter { it.amount < 0 }.sumOf { it.amount }, cur))
                        }
                        Text(
                            "Card bills are listed but don't lower the balance below: what you owe is already counted in it. Your day-to-day spending isn't included.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (items.isEmpty()) {
                item { Text("Nothing due in the next $days days.", Modifier.padding(16.dp)) }
            }
            var running = inputs.balance
            items.groupBy { it.date }.forEach { (day, dayItems) ->
                running += dayItems.filter { it.affectsBalance }.sumOf { it.amount }
                val after = running
                item(key = "day-$day") {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
                        Text(
                            "${LocalDate.ofEpochDay(day).format(DayFormat)} · ${dueLabel(day, today).removePrefix("due ")}",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text("Balance after ${formatAmount(after, cur)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                items(dayItems) { UpcomingRow(it) }
            }
        }
    }
}

@Composable
fun UpcomingRow(item: Upcoming) {
    val cur = appCurrency
    ListItem(
        headlineContent = { Text(item.title) },
        supportingContent = {
            Text(
                (if (item.overdue) "Overdue · " else "") + item.detail,
                color = if (item.overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingContent = {
            when {
                item.amount > 0 -> Text("+${formatAmount(item.amount, cur)}", color = MaterialTheme.colorScheme.primary)
                item.amount < 0 -> Text("-${formatAmount(-item.amount, cur)}")
                else -> Unit
            }
        },
        // Transparent so the row blends into the Home card as well as the plain page.
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

package com.lowdevco.fynzo.ui.networth

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lowdevco.fynzo.data.Asset
import com.lowdevco.fynzo.data.AssetKind
import com.lowdevco.fynzo.data.FynzoDatabase
import com.lowdevco.fynzo.data.NetWorth
import com.lowdevco.fynzo.data.amountInputText
import com.lowdevco.fynzo.data.formatAmount
import com.lowdevco.fynzo.data.netWorth
import com.lowdevco.fynzo.data.now
import com.lowdevco.fynzo.data.parseAmount
import com.lowdevco.fynzo.db
import com.lowdevco.fynzo.ui.DropdownField
import com.lowdevco.fynzo.ui.appCurrency
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

class NetWorthViewModel(private val db: FynzoDatabase) : ViewModel() {
    val assets = db.assets().observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val netWorth = combine(
        db.accounts().observeWithBalance(), db.assets().observeAll(), db.debts().observeAll(), db.subscriptions().observeAll(), db.txns().observeFdFlows(),
    ) { accounts, assets, debts, recurring, fdFlows -> netWorth(accounts, assets, debts, recurring, fdFlows, LocalDate.now().toEpochDay()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NetWorth(0, 0, 0, 0, 0, 0, 0))

    fun save(asset: Asset) = viewModelScope.launch { db.assets().upsert(asset.copy(updatedAt = now())) }
    fun delete(id: String) = viewModelScope.launch { db.assets().softDelete(id) }

    companion object {
        val Factory = viewModelFactory { initializer { NetWorthViewModel(db) } }
    }
}

val AssetKind.label get() = when (this) {
    AssetKind.FD -> "Fixed deposit"
    AssetKind.MUTUAL_FUND -> "Mutual fund"
    AssetKind.STOCKS -> "Stocks"
    AssetKind.GOLD -> "Gold"
    AssetKind.PPF_EPF -> "PPF / EPF"
    AssetKind.PROPERTY -> "Property"
    AssetKind.OTHER -> "Other"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetWorthScreen(onBack: () -> Unit, vm: NetWorthViewModel = viewModel(factory = NetWorthViewModel.Factory)) {
    val assets by vm.assets.collectAsStateWithLifecycle()
    val nw by vm.netWorth.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Asset?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Net worth") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { editing = Asset(name = "", kind = AssetKind.MUTUAL_FUND, value = 0) }) {
                Icon(Icons.Filled.Add, contentDescription = "Add investment or asset")
            }
        },
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            item {
                Card(Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Net worth", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(formatAmount(nw.total, appCurrency), style = MaterialTheme.typography.headlineMedium)
                        Line("Bank, cash & cards", nw.everyday)
                        Line("Fixed deposits (with interest so far)", nw.fds)
                        Line("Savings jars", nw.jars)
                        Line("Other investments & assets", nw.assets)
                        Line("Owed to you", nw.owedToYou)
                        Line("You owe people", -nw.youOwe)
                        Line("EMIs still to pay", -nw.loans)
                    }
                }
            }
            item {
                Text("Other investments & assets", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleMedium)
            }
            if (assets.isEmpty()) {
                item {
                    Text(
                        "Add mutual funds, stocks, gold, PPF or property with today's value and update it whenever you like. FDs live under More → Fixed deposits.",
                        Modifier.padding(16.dp),
                    )
                }
            }
            items(assets, key = { it.id }) { a ->
                ListItem(
                    headlineContent = { Text(a.name) },
                    supportingContent = { Text(a.kind.label) },
                    trailingContent = { Text(formatAmount(a.value, appCurrency), style = MaterialTheme.typography.titleSmall) },
                    modifier = Modifier.clickable { editing = a },
                )
            }
        }
    }

    editing?.let { asset ->
        AssetDialog(
            asset = asset,
            isNew = assets.none { it.id == asset.id },
            onDismiss = { editing = null },
            onSave = { vm.save(it); editing = null },
            onDelete = { vm.delete(asset.id); editing = null },
        )
    }
}

@Composable
private fun Line(label: String, amount: Long) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(formatAmount(amount, appCurrency), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun AssetDialog(asset: Asset, isNew: Boolean, onDismiss: () -> Unit, onSave: (Asset) -> Unit, onDelete: () -> Unit) {
    val cur = appCurrency
    var name by remember { mutableStateOf(asset.name) }
    var kind by remember { mutableStateOf(asset.kind) }
    var valueText by remember { mutableStateOf(if (isNew) "" else amountInputText(asset.value, cur)) }
    val value = parseAmount(valueText, cur)?.takeIf { it >= 0 }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "New investment or asset" else "Edit ${asset.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // FDs are real accounts now (More → Fixed deposits); the FD kind only exists for old backups.
                DropdownField("Type", AssetKind.entries - AssetKind.FD, kind, { it.label }, { kind = it })
                OutlinedTextField(name, { name = it }, label = { Text("Name, e.g. SBI FD") }, singleLine = true)
                OutlinedTextField(
                    valueText, { valueText = it },
                    label = { Text("Current value") },
                    isError = valueText.isNotBlank() && value == null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                if (!isNew) TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && value != null, onClick = { onSave(asset.copy(name = name.trim(), kind = kind, value = value!!)) }) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

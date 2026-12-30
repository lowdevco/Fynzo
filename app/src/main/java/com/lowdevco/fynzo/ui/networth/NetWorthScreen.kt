package com.lowdevco.fynzo.ui.networth

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import com.lowdevco.fynzo.ui.RecordRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.lowdevco.fynzo.ui.PageHeader
import com.lowdevco.fynzo.ui.EmptyPanel
import com.lowdevco.fynzo.withDockSpace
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
    var viewing by remember { mutableStateOf<Asset?>(null) }
    var editing by remember { mutableStateOf<Asset?>(null) }
    var deletingAsset by remember { mutableStateOf<Asset?>(null) }

    val add = { editing = Asset(name = "", kind = AssetKind.MUTUAL_FUND, value = 0) }

    Scaffold(
        topBar = { PageHeader("Net worth", onBack, action = "Add", onAction = add) },
    ) { padding ->
        LazyColumn(contentPadding = padding.withDockSpace()) {
            item {
                com.lowdevco.fynzo.ui.Summary("Net worth", nw.total, appCurrency)
                Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    com.lowdevco.fynzo.ui.InsetGroup("Breakdown") {
                        val lines = listOf(
                            "Bank, cash & cards" to nw.everyday,
                            "Fixed deposits (with interest)" to nw.fds,
                            "Savings jars" to nw.jars,
                            "Other investments & assets" to nw.assets,
                            "Owed to you" to nw.owedToYou,
                            "You owe people" to -nw.youOwe,
                            "Loans and EMIs" to -nw.loans,
                        )
                        lines.forEachIndexed { idx, (lbl, amt) ->
                            if (idx > 0) com.lowdevco.fynzo.ui.InsetDivider()
                            Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                                Line(lbl, amt)
                            }
                        }
                    }
                }
            }
            item {
                Text("Other investments & assets", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleMedium)
            }
            if (assets.isEmpty()) {
                item {
                    EmptyPanel("No investments yet", "Record stocks, gold or property. Track deposits under Fixed deposits.", com.lowdevco.fynzo.R.drawable.ic_networth, "Add an investment", add)
                }
            }
            items(assets, key = { it.id }) { a ->
                RecordRow(
                    headlineContent = { Text(a.name) },
                    supportingContent = { Text(a.kind.label) },
                    trailingContent = { Text(formatAmount(a.value, appCurrency), style = MaterialTheme.typography.titleSmall) },
                    modifier = Modifier.clickable { viewing = a },
                )
            }
        }
    }

    viewing?.let { asset ->
        com.lowdevco.fynzo.ui.FynzoDetailSheet(
            title = asset.name,
            heroValue = formatAmount(asset.value, appCurrency),
            heroSubtitle = asset.kind.label,
            badge = asset.kind.label,
            icon = { com.lowdevco.fynzo.ui.categories.IconBadge(androidx.compose.ui.res.painterResource(com.lowdevco.fynzo.R.drawable.ic_networth), MaterialTheme.colorScheme.primary, 56.dp) },
            details = listOf(
                "Name" to asset.name,
                "Type" to asset.kind.label,
                "Current value" to formatAmount(asset.value, appCurrency),
            ),
            onDismiss = { viewing = null },
            onEdit = { viewing = null; editing = asset },
            onDelete = { viewing = null; deletingAsset = asset },
        )
    }

    deletingAsset?.let { asset ->
        com.lowdevco.fynzo.ui.FynzoDeleteDialog(
            title = "Delete ${asset.name}?",
            message = "This removes ${asset.name} from your net worth.",
            onDismiss = { deletingAsset = null },
            onConfirm = { vm.delete(asset.id); deletingAsset = null },
        )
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

    var confirmDelete by remember { mutableStateOf(false) }

    com.lowdevco.fynzo.ui.FynzoFormDialog(
        title = if (isNew) "New investment or asset" else "Edit ${asset.name}",
        confirmLabel = "Save",
        confirmEnabled = name.isNotBlank() && value != null,
        onDismiss = onDismiss,
        onConfirm = { onSave(asset.copy(name = name.trim(), kind = kind, value = value!!)) },
        onDelete = if (!isNew) ({ confirmDelete = true }) else null,
    ) {
        DropdownField("Type", AssetKind.entries - AssetKind.FD, kind, { it.label }, { kind = it })
        OutlinedTextField(name, { name = it }, label = { Text("Name, e.g. SBI FD") }, singleLine = true,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            valueText, { valueText = it },
            label = { Text("Current value") },
            isError = valueText.isNotBlank() && value == null,
            singleLine = true,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
    }

    if (confirmDelete) {
        com.lowdevco.fynzo.ui.FynzoDeleteDialog(
            title = "Delete ${asset.name}?",
            message = "This removes ${asset.name} from your net worth.",
            onDismiss = { confirmDelete = false },
            onConfirm = onDelete,
        )
    }
}

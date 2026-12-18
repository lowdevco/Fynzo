package com.lowdevco.fynzo.ui.debts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lowdevco.fynzo.data.Account
import com.lowdevco.fynzo.data.Debt
import com.lowdevco.fynzo.data.DebtDirection
import com.lowdevco.fynzo.data.DebtPayment
import com.lowdevco.fynzo.data.DebtRow
import com.lowdevco.fynzo.data.FynzoDatabase
import com.lowdevco.fynzo.data.amountInputText
import com.lowdevco.fynzo.data.dueLabel
import com.lowdevco.fynzo.data.formatAmount
import com.lowdevco.fynzo.data.now
import com.lowdevco.fynzo.data.parseAmount
import com.lowdevco.fynzo.db
import com.lowdevco.fynzo.data.isEveryday
import com.lowdevco.fynzo.ui.DateField
import com.lowdevco.fynzo.ui.DayFormat
import com.lowdevco.fynzo.ui.DropdownField
import com.lowdevco.fynzo.ui.appCurrency
import com.lowdevco.fynzo.ui.rememberAskNotifications
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class DebtsViewModel(private val db: FynzoDatabase) : ViewModel() {
    val debts = db.debts().observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val accounts = db.accounts().observeWithBalance().map { list -> list.map { it.account }.filter { it.type.isEveryday } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    /** The debt whose repayments the open dialog shows. */
    val openDebt = MutableStateFlow<String?>(null)
    val payments = openDebt.flatMapLatest { id -> id?.let { db.debts().observePayments(it) } ?: emptyFlow() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun save(debt: Debt) = viewModelScope.launch { db.debts().upsert(debt.copy(updatedAt = now())) }
    fun delete(id: String) = viewModelScope.launch { db.debts().delete(id) }
    fun repay(debt: Debt, amount: Long) = viewModelScope.launch {
        db.debts().upsertPayment(DebtPayment(debtId = debt.id, amount = amount, date = LocalDate.now().toEpochDay(), accountId = debt.accountId))
    }
    fun deletePayment(id: String) = viewModelScope.launch { db.debts().softDeletePayment(id) }

    companion object {
        val Factory = viewModelFactory { initializer { DebtsViewModel(db) } }
    }
}

private val DebtRow.left get() = debt.amount - repaid

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebtsScreen(onBack: () -> Unit, vm: DebtsViewModel = viewModel(factory = DebtsViewModel.Factory)) {
    val debts by vm.debts.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val payments by vm.payments.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Debt?>(null) }
    val askNotifications = rememberAskNotifications()
    val today = LocalDate.now().toEpochDay()
    val open = debts.filter { it.left > 0 }

    fun openDialog(debt: Debt?) {
        editing = debt
        vm.openDebt.value = debt?.id
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Lend & Borrow") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = {
                openDialog(Debt(person = "", direction = DebtDirection.LENT, amount = 0, date = today, accountId = accounts.firstOrNull()?.id))
            }) { Icon(Icons.Filled.Add, contentDescription = "Add lend or borrow") }
        },
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            item {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Total("You'll get back", open.filter { it.debt.direction == DebtDirection.LENT }.sumOf { it.left }, Modifier.weight(1f))
                    Total("You owe", open.filter { it.debt.direction == DebtDirection.BORROWED }.sumOf { it.left }, Modifier.weight(1f))
                }
            }
            if (debts.isEmpty()) {
                item {
                    Text(
                        "Track money you lend to friends and family, or borrow from them. It never counts as income or spending.",
                        Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
            items(debts, key = { it.debt.id }) { row ->
                val d = row.debt
                val lent = d.direction == DebtDirection.LENT
                val overdue = row.left > 0 && d.dueDate != null && d.dueDate < today
                ListItem(
                    headlineContent = { Text(d.person) },
                    supportingContent = {
                        Text(
                            buildList {
                                add("${if (lent) "Lent" else "Borrowed"} ${formatAmount(d.amount, appCurrency)} on ${LocalDate.ofEpochDay(d.date).format(DayFormat)}")
                                if (row.repaid > 0) add("${formatAmount(row.repaid, appCurrency)} repaid")
                                if (row.left > 0 && d.dueDate != null) add("Due ${LocalDate.ofEpochDay(d.dueDate).format(DayFormat)} (${dueLabel(d.dueDate, today)})")
                                if (d.note.isNotBlank()) add(d.note)
                            }.joinToString("\n"),
                            color = if (overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    trailingContent = {
                        Text(
                            if (row.left <= 0) "Settled" else (if (lent) "gets " else "owe ") + formatAmount(row.left, appCurrency),
                            style = MaterialTheme.typography.titleSmall,
                        )
                    },
                    modifier = Modifier.clickable { openDialog(d) },
                )
            }
        }
    }

    editing?.let { debt ->
        DebtDialog(
            debt = debt,
            row = debts.find { it.debt.id == debt.id },
            payments = payments,
            accounts = accounts,
            onDismiss = { openDialog(null) },
            onSave = {
                vm.save(it)
                if (it.dueDate != null) askNotifications() // reminded the day before and on the day
                openDialog(null)
            },
            onDelete = { vm.delete(debt.id); openDialog(null) },
            onRepay = { vm.repay(debt, it) },
            onDeletePayment = vm::deletePayment,
        )
    }
}

@Composable
private fun Total(label: String, amount: Long, modifier: Modifier) {
    Card(modifier) {
        Column(Modifier.padding(16.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(formatAmount(amount, appCurrency), style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun DebtDialog(
    debt: Debt,
    row: DebtRow?,
    payments: List<DebtPayment>,
    accounts: List<Account>,
    onDismiss: () -> Unit,
    onSave: (Debt) -> Unit,
    onDelete: () -> Unit,
    onRepay: (Long) -> Unit,
    onDeletePayment: (String) -> Unit,
) {
    val isNew = row == null
    val cur = appCurrency
    var direction by remember { mutableStateOf(debt.direction) }
    var person by remember { mutableStateOf(debt.person) }
    var amountText by remember { mutableStateOf(if (isNew) "" else amountInputText(debt.amount, cur)) }
    var date by remember { mutableStateOf(debt.date) }
    var dueDate by remember { mutableStateOf(debt.dueDate) }
    var accountId by remember { mutableStateOf(debt.accountId) }
    var note by remember { mutableStateOf(debt.note) }
    var repayText by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    val amount = parseAmount(amountText, cur)?.takeIf { it > 0 }
    val left = row?.let { it.debt.amount - it.repaid } ?: 0
    val repay = parseAmount(repayText, cur)?.takeIf { it in 1..left }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "Lend or borrow" else person) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(direction == DebtDirection.LENT, { direction = DebtDirection.LENT }, label = { Text("I lent") })
                    FilterChip(direction == DebtDirection.BORROWED, { direction = DebtDirection.BORROWED }, label = { Text("I borrowed") })
                }
                OutlinedTextField(person, { person = it }, label = { Text("Person") }, singleLine = true)
                OutlinedTextField(
                    amountText, { amountText = it },
                    label = { Text("Amount") },
                    isError = amountText.isNotBlank() && amount == null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                DropdownField(
                    label = if (direction == DebtDirection.LENT) "Paid from" else "Received in",
                    options = listOf<Account?>(null) + accounts,
                    selected = accounts.find { it.id == accountId },
                    optionLabel = { it?.name ?: "No account (just keep track)" },
                    onSelect = { accountId = it?.id },
                )
                DateField("Date", date, { if (it != null) date = it })
                DateField("Due", dueDate, { dueDate = it }, allowClear = true)
                if (dueDate != null) Text("You'll get a reminder the day before and on the day.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(note, { note = it }, label = { Text("Note (optional)") }, singleLine = true)

                if (!isNew) {
                    HorizontalDivider()
                    Text(
                        if (left > 0) "${formatAmount(left, cur)} still to ${if (debt.direction == DebtDirection.LENT) "get back" else "repay"}" else "Settled",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    payments.forEach { p ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${formatAmount(p.amount, cur)} on ${LocalDate.ofEpochDay(p.date).format(DayFormat)}", Modifier.weight(1f))
                            IconButton(onClick = { onDeletePayment(p.id) }) { Icon(Icons.Filled.Close, contentDescription = "Remove repayment") }
                        }
                    }
                    if (left > 0) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                repayText, { repayText = it },
                                label = { Text("Repayment") },
                                isError = repayText.isNotBlank() && repay == null,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f),
                            )
                            FilledTonalButton(enabled = repay != null, onClick = { onRepay(repay!!); repayText = "" }) { Text("Add") }
                        }
                        OutlinedButton(onClick = { onRepay(left) }, modifier = Modifier.fillMaxWidth()) { Text("Settle in full (${formatAmount(left, cur)})") }
                    }
                    TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = person.isNotBlank() && amount != null,
                onClick = {
                    onSave(debt.copy(direction = direction, person = person.trim(), amount = amount!!, date = date, dueDate = dueDate, accountId = accountId, note = note.trim()))
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (isNew) "Cancel" else "Close") } },
    )

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this record?") },
            text = { Text("It and its repayments are removed, and account balances go back to how they were.") },
            confirmButton = { TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

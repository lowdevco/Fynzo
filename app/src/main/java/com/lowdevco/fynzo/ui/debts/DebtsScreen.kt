package com.lowdevco.fynzo.ui.debts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import com.lowdevco.fynzo.ui.Segments
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.lowdevco.fynzo.ui.RecordRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.lowdevco.fynzo.ui.AccountBadge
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
    fun repay(debt: Debt, amount: Long, accountId: String? = debt.accountId) = viewModelScope.launch {
        db.debts().repay(DebtPayment(debtId = debt.id, amount = amount, date = LocalDate.now().toEpochDay(), accountId = accountId))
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
    var viewing by remember { mutableStateOf<DebtRow?>(null) }
    var editing by remember { mutableStateOf<Debt?>(null) }
    var deletingDebt by remember { mutableStateOf<Debt?>(null) }
    val askNotifications = rememberAskNotifications()
    val today = LocalDate.now().toEpochDay()
    val open = debts.filter { it.left > 0 }

    fun openDialog(debt: Debt?) {
        editing = debt
        vm.openDebt.value = debt?.id
    }

    val add = { openDialog(Debt(person = "", direction = DebtDirection.LENT, amount = 0, date = today, accountId = accounts.firstOrNull()?.id)) }

    Scaffold(
        topBar = { PageHeader("Lend & Borrow", onBack, action = "Add", onAction = add) },
    ) { padding ->
        LazyColumn(contentPadding = padding.withDockSpace()) {
            item {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Total("You'll get back", open.filter { it.debt.direction == DebtDirection.LENT }.sumOf { it.left }, Modifier.weight(1f))
                    Total("You owe", open.filter { it.debt.direction == DebtDirection.BORROWED }.sumOf { it.left }, Modifier.weight(1f))
                }
            }
            if (debts.isEmpty()) {
                item {
                    EmptyPanel("No loans yet", "Track money you lend or borrow, separately from income and expenses.", com.lowdevco.fynzo.R.drawable.ic_debts, "Add a loan", add)
                }
            } else {
                item {
                    androidx.compose.foundation.layout.Box(Modifier.padding(horizontal = 16.dp)) {
                        com.lowdevco.fynzo.ui.InsetGroup("Records") {
                            debts.forEachIndexed { idx, row ->
                                if (idx > 0) com.lowdevco.fynzo.ui.InsetDivider()
                                val d = row.debt
                                val lent = d.direction == DebtDirection.LENT
                                val overdue = row.left > 0 && d.dueDate != null && d.dueDate < today
                                val badgeBg = if (lent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                                val badgeFg = if (lent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                Row(
                                    Modifier.fillMaxWidth().clickable { viewing = row; vm.openDebt.value = d.id }
                                        .padding(horizontal = 14.dp, vertical = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    androidx.compose.foundation.layout.Box(
                                        Modifier.size(40.dp).background(badgeBg, CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            d.person.trim().take(1).uppercase().ifEmpty { "?" },
                                            style = MaterialTheme.typography.titleSmall,
                                            color = badgeFg,
                                        )
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(d.person, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            buildList {
                                                add("${if (lent) "Lent" else "Borrowed"} · ${LocalDate.ofEpochDay(d.date).format(DayFormat)}")
                                                if (row.left > 0 && d.dueDate != null) add("Due ${dueLabel(d.dueDate, today)}")
                                                if (d.note.isNotBlank()) add(d.note)
                                            }.joinToString(" · "),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            if (row.left <= 0) "Settled" else formatAmount(row.left, appCurrency),
                                            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                                            color = if (row.left <= 0) MaterialTheme.colorScheme.onSurfaceVariant else badgeFg,
                                        )
                                        if (row.left > 0) {
                                            Text(
                                                if (lent) "gets back" else "you owe",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    viewing?.let { stale ->
        // Read the live row so a sync or an earlier repayment can't leave "Settle in full" with an old amount.
        val row = debts.find { it.debt.id == stale.debt.id } ?: stale
        val d = row.debt
        val lent = d.direction == DebtDirection.LENT
        val cur = appCurrency
        val accName = accounts.find { it.id == d.accountId }?.name ?: "No account"
        com.lowdevco.fynzo.ui.FynzoDetailSheet(
            title = d.person,
            heroValue = if (row.left <= 0) "Settled" else formatAmount(row.left, cur),
            heroSubtitle = if (row.left <= 0) "All ${formatAmount(d.amount, cur)} settled"
            else (if (lent) "Owed to you" else "You owe") + " · Total ${formatAmount(d.amount, cur)}",
            heroColor = if (row.left <= 0) MaterialTheme.colorScheme.onSurfaceVariant else if (lent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            badge = if (row.left <= 0) "Settled" else if (lent) "I lent" else "I borrowed",
            badgeColor = if (lent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            icon = { com.lowdevco.fynzo.ui.categories.IconBadge(androidx.compose.ui.res.painterResource(com.lowdevco.fynzo.R.drawable.ic_debts), if (lent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, 56.dp) },
            details = listOf(
                "Person" to d.person,
                "Original amount" to formatAmount(d.amount, cur),
                "Repaid so far" to formatAmount(row.repaid, cur),
                "Date" to LocalDate.ofEpochDay(d.date).format(DayFormat),
                "Due date" to (d.dueDate?.let { "${LocalDate.ofEpochDay(it).format(DayFormat)} (${dueLabel(it, today)})" } ?: ""),
                "Account" to accName,
                "Note" to d.note,
            ),
            onDismiss = { viewing = null; vm.openDebt.value = null },
            onEdit = { viewing = null; openDialog(d) },
            onDelete = { viewing = null; deletingDebt = d },
            extraActionLabel = if (row.left > 0) "Settle in full" else null,
            onExtraAction = if (row.left > 0) ({ vm.repay(d, row.left); viewing = null; vm.openDebt.value = null }) else null,
        )
    }

    deletingDebt?.let { debt ->
        com.lowdevco.fynzo.ui.FynzoDeleteDialog(
            title = "Delete this record?",
            message = "It and its repayments are removed, and account balances go back to how they were.",
            onDismiss = { deletingDebt = null },
            onConfirm = { vm.delete(debt.id); deletingDebt = null },
        )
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
            onRepay = { amount, accountId -> vm.repay(debt, amount, accountId) },
            onDeletePayment = vm::deletePayment,
        )
    }
}

@Composable
private fun Total(label: String, amount: Long, modifier: Modifier) {
    androidx.compose.material3.Surface(
        modifier,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = com.lowdevco.fynzo.ui.fynzoCardBorder(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(formatAmount(amount, appCurrency), style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"))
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
    onRepay: (Long, String?) -> Unit,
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

    com.lowdevco.fynzo.ui.FynzoFormDialog(
        title = if (isNew) "Lend or borrow" else person,
        confirmLabel = "Save",
        confirmEnabled = person.isNotBlank() && amount != null && amount >= (row?.repaid ?: 0L),
        onDismiss = onDismiss,
        onConfirm = {
            onSave(debt.copy(direction = direction, person = person.trim(), amount = amount!!, date = date, dueDate = dueDate, accountId = accountId, note = note.trim()))
        },
        onDelete = if (!isNew) ({ confirmDelete = true }) else null,
    ) {
        Segments(listOf("I lent", "I borrowed"), direction.ordinal) { direction = DebtDirection.entries[it] }
        OutlinedTextField(person, { person = it }, label = { Text("Person") }, singleLine = true,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            amountText, { amountText = it },
            label = { Text("Amount") },
            isError = amountText.isNotBlank() && (amount == null || amount < (row?.repaid ?: 0L)),
            singleLine = true,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
        DropdownField(
            label = if (direction == DebtDirection.LENT) "Paid from" else "Received in",
            options = listOf<Account?>(null) + accounts,
            selected = accounts.find { it.id == accountId },
            optionLabel = { it?.name ?: "No account (just keep track)" },
            onSelect = { accountId = it?.id },
            optionIcon = { AccountBadge(it) },
        )
        DateField("Date", date, { if (it != null) date = it })
        DateField("Due", dueDate, { dueDate = it }, allowClear = true)
        if (dueDate != null) Text("You'll get a reminder the day before and on the day.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(note, { note = it }, label = { Text("Note (optional)") }, singleLine = true,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())

        if (!isNew) {
            com.lowdevco.fynzo.ui.InsetDivider()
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
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(enabled = repay != null, onClick = com.lowdevco.fynzo.ui.rememberOnce { onRepay(repay!!, accountId); repayText = "" }) { Text("Add") }
                }
                OutlinedButton(onClick = com.lowdevco.fynzo.ui.rememberOnce { onRepay(left, accountId) }, modifier = Modifier.fillMaxWidth()) { Text("Settle in full (${formatAmount(left, cur)})") }
            }
        }
    }

    if (confirmDelete) {
        com.lowdevco.fynzo.ui.FynzoDeleteDialog(
            title = "Delete this record?",
            message = "It and its repayments are removed, and account balances go back to how they were.",
            onDismiss = { confirmDelete = false },
            onConfirm = onDelete,
        )
    }
}

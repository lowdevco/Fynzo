package com.lowdevco.fynzo.ui.fds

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.lowdevco.fynzo.data.AccountType
import com.lowdevco.fynzo.data.AccountWithBalance
import com.lowdevco.fynzo.data.FynzoDatabase
import com.lowdevco.fynzo.data.Txn
import com.lowdevco.fynzo.data.TxnType
import com.lowdevco.fynzo.data.amountInputText
import com.lowdevco.fynzo.data.fdValue
import com.lowdevco.fynzo.data.formatAmount
import com.lowdevco.fynzo.data.isEveryday
import com.lowdevco.fynzo.data.now
import com.lowdevco.fynzo.data.parseAmount
import com.lowdevco.fynzo.db
import com.lowdevco.fynzo.ui.DateField
import com.lowdevco.fynzo.ui.DayFormat
import com.lowdevco.fynzo.ui.DropdownField
import com.lowdevco.fynzo.ui.MoveMoneyDialog
import com.lowdevco.fynzo.ui.appCurrency
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

private fun today() = LocalDate.now().toEpochDay()

class FdsViewModel(private val db: FynzoDatabase) : ViewModel() {
    val all = db.accounts().observeWithBalance().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val flows = db.txns().observeFdFlows().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private fun transfer(from: Account, to: Account, amount: Long, date: Long, note: String = "") =
        Txn(accountId = from.id, toAccountId = to.id, amount = amount, type = TxnType.TRANSFER, date = date, note = note)

    fun create(fd: Account, amount: Long, from: Account?) = viewModelScope.launch { db.accounts().createFd(fd, amount, from?.id) }
    fun save(fd: Account) = viewModelScope.launch { db.accounts().upsert(fd.copy(updatedAt = now())) }
    fun delete(id: String) = viewModelScope.launch { db.accounts().delete(id) }
    fun move(from: Account, to: Account, amount: Long) = viewModelScope.launch {
        db.txns().upsert(Txn(accountId = from.id, toAccountId = to.id, amount = amount, type = TxnType.TRANSFER, date = today()))
    }
    fun close(fd: AccountWithBalance, received: Long, to: Account) = viewModelScope.launch {
        db.accounts().closeFd(fd.account.id, fd.balance, received, to.id, today())
    }

    companion object {
        val Factory = viewModelFactory { initializer { FdsViewModel(db) } }
    }
}

private sealed interface Action { val fd: AccountWithBalance }
private data class AddMoney(override val fd: AccountWithBalance) : Action
private data class Withdraw(override val fd: AccountWithBalance) : Action
private data class Close(override val fd: AccountWithBalance) : Action

/** "7.25" -> 725 basis points. */
private fun parseRate(text: String) = parseAmount(text, "INR")?.takeIf { it in 0..5_000 }?.toInt()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FdsScreen(onBack: () -> Unit, vm: FdsViewModel = viewModel(factory = FdsViewModel.Factory)) {
    val all by vm.all.collectAsStateWithLifecycle()
    val flows by vm.flows.collectAsStateWithLifecycle()
    val fds = all.filter { it.account.type == AccountType.FD }
    val everyday = all.filter { it.account.type.isEveryday }.map { it.account }
    var editing by remember { mutableStateOf<Account?>(null) }
    var action by remember { mutableStateOf<Action?>(null) }
    val cur = appCurrency
    val today = today()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Fixed deposits") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = {
                editing = Account(name = "", type = AccountType.FD, openingBalance = 0, currency = cur, startDate = today)
            }) { Icon(Icons.Filled.Add, contentDescription = "Add fixed deposit") }
        },
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            item {
                val open = fds.filter { it.balance > 0 }
                Text(
                    if (fds.isEmpty()) "Track your FDs: amount, interest rate and maturity. Fynzo estimates the value with quarterly compounding, like Indian banks."
                    else "FDs worth about ${formatAmount(open.sumOf { fdValue(it.account, flows, today) }, cur)} today",
                    Modifier.padding(16.dp),
                    style = if (fds.isEmpty()) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleMedium,
                )
            }
            items(fds, key = { it.account.id }) { row ->
                val fd = row.account
                val closed = row.balance <= 0
                val value = fdValue(fd, flows, today)
                val cards = all.filter { it.account.securedByFdId == fd.id }.map { it.account.name }
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clickable { editing = fd }) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row {
                            Text(fd.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Text(if (closed) "Closed" else formatAmount(value, cur), style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            buildList {
                                add("Deposited ${formatAmount(row.balance.coerceAtLeast(0), cur)}" + (fd.interestRate?.let { " at ${amountInputText(it.toLong(), "INR")}%" } ?: ""))
                                if (!closed && value > row.balance) add("Interest so far ≈ ${formatAmount(value - row.balance, cur)}")
                                fd.maturityDate?.let { m ->
                                    val atMaturity = fdValue(fd, flows, m)
                                    add("Matures ${LocalDate.ofEpochDay(m).format(DayFormat)}" + if (!closed) " · ≈ ${formatAmount(atMaturity, cur)}" else "")
                                }
                                if (cards.isNotEmpty()) add("Backs the limit of ${cards.joinToString()}")
                            }.joinToString("\n"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!closed) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(onClick = { action = AddMoney(row) }) { Text("Add") }
                                OutlinedButton(onClick = { action = Withdraw(row) }) { Text("Withdraw") }
                                OutlinedButton(onClick = { action = Close(row) }) { Text("Close FD") }
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { fd ->
        FdDialog(
            fd = fd,
            isNew = fds.none { it.account.id == fd.id },
            accounts = everyday,
            onDismiss = { editing = null },
            onCreate = { newFd, amount, from -> vm.create(newFd, amount, from); editing = null },
            onSave = { vm.save(it); editing = null },
            onDelete = { vm.delete(fd.id); editing = null },
        )
    }

    when (val a = action) {
        is AddMoney -> MoveMoneyDialog(
            title = "Add to ${a.fd.account.name}", target = a.fd.account, into = true, accounts = everyday,
            onDismiss = { action = null }, onMove = { amount, acc -> vm.move(acc, a.fd.account, amount); action = null },
        )
        is Withdraw -> MoveMoneyDialog(
            title = "Withdraw from ${a.fd.account.name}", target = a.fd.account, into = false, accounts = everyday, max = a.fd.balance,
            note = "Moves part of the deposit back. Use Close FD to record the interest when it ends.",
            onDismiss = { action = null }, onMove = { amount, acc -> vm.move(a.fd.account, acc, amount); action = null },
        )
        is Close -> CloseDialog(
            fd = a.fd,
            estimate = fdValue(a.fd.account, flows, today),
            accounts = everyday,
            backsCards = all.filter { it.account.securedByFdId == a.fd.account.id }.map { it.account.name },
            onDismiss = { action = null },
            onClose = { received, acc -> vm.close(a.fd, received, acc); action = null },
        )
        null -> Unit
    }
}

@Composable
private fun FdDialog(
    fd: Account,
    isNew: Boolean,
    accounts: List<Account>,
    onDismiss: () -> Unit,
    onCreate: (Account, Long, Account?) -> Unit,
    onSave: (Account) -> Unit,
    onDelete: () -> Unit,
) {
    val cur = appCurrency
    var name by remember { mutableStateOf(fd.name) }
    var amountText by remember { mutableStateOf("") }
    var from by remember { mutableStateOf(accounts.firstOrNull()) }
    var rateText by remember { mutableStateOf(fd.interestRate?.let { amountInputText(it.toLong(), "INR") } ?: "") }
    var start by remember { mutableStateOf(fd.startDate ?: LocalDate.now().toEpochDay()) }
    var maturity by remember { mutableStateOf(fd.maturityDate) }
    var confirmDelete by remember { mutableStateOf(false) }
    val amount = parseAmount(amountText, cur)?.takeIf { it > 0 }
    val rate = if (rateText.isBlank()) null else parseRate(rateText)
    val datesOk = maturity == null || maturity!! > start
    val valid = name.isNotBlank() && (rateText.isBlank() || rate != null) && datesOk && (!isNew || amount != null)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "New fixed deposit" else "Edit ${fd.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name, e.g. SBI FD") }, singleLine = true)
                if (isNew) {
                    OutlinedTextField(
                        amountText, { amountText = it },
                        label = { Text("Amount deposited") },
                        isError = amountText.isNotBlank() && amount == null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    DropdownField(
                        label = "Paid from",
                        options = listOf<Account?>(null) + accounts,
                        selected = from,
                        optionLabel = { it?.name ?: "Already open (not from a Fynzo account)" },
                        onSelect = { from = it },
                    )
                }
                OutlinedTextField(
                    rateText, { rateText = it },
                    label = { Text("Interest rate, % a year") },
                    isError = rateText.isNotBlank() && rate == null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                DateField("Start", start, { if (it != null) start = it })
                DateField("Maturity", maturity, { maturity = it }, allowClear = true)
                if (!datesOk) Text("Maturity must be after the start date.", color = MaterialTheme.colorScheme.error)
                if (!isNew) TextButton(onClick = { confirmDelete = true }) { Text("Delete FD", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                val updated = fd.copy(name = name.trim(), interestRate = rate, startDate = start, maturityDate = maturity)
                if (isNew) onCreate(updated, amount!!, from) else onSave(updated)
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${fd.name}?") },
            text = { Text("Its record and transfers are removed, so money moved in goes back to the accounts it came from. To record the FD ending, use Close FD instead.") },
            confirmButton = { TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun CloseDialog(
    fd: AccountWithBalance,
    estimate: Long,
    accounts: List<Account>,
    backsCards: List<String>,
    onDismiss: () -> Unit,
    onClose: (Long, Account) -> Unit,
) {
    val cur = appCurrency
    var receivedText by remember { mutableStateOf(amountInputText(estimate, cur)) }
    var to by remember { mutableStateOf(accounts.firstOrNull()) }
    val received = parseAmount(receivedText, cur)?.takeIf { it > 0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Close ${fd.account.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    receivedText, { receivedText = it },
                    label = { Text("Amount the bank paid") },
                    isError = received == null,
                    supportingText = { Text("Estimate ${formatAmount(estimate, cur)}. Use the exact figure from your bank.") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                DropdownField("Paid into", accounts, to, { it?.name ?: "Choose account" }, { to = it })
                received?.let {
                    val diff = it - fd.balance
                    Text(
                        when {
                            diff > 0 -> "${formatAmount(diff, cur)} is recorded as interest income."
                            diff < 0 -> "${formatAmount(-diff, cur)} less than deposited is recorded as an early-closure penalty."
                            else -> "No interest is recorded."
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (backsCards.isNotEmpty()) {
                    Text(
                        "This FD backs the limit of ${backsCards.joinToString()}. Closing it usually closes or lowers that card's limit; check with your bank first.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = received != null && to != null, onClick = { onClose(received!!, to!!) }) { Text("Close FD") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

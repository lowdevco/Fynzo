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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.lowdevco.fynzo.ui.PageHeader
import com.lowdevco.fynzo.ui.Summary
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
import com.lowdevco.fynzo.data.parseRate
import com.lowdevco.fynzo.db
import com.lowdevco.fynzo.ui.DateField
import com.lowdevco.fynzo.ui.DayFormat
import com.lowdevco.fynzo.ui.AccountBadge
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
        val txn = Txn(accountId = from.id, toAccountId = to.id, amount = amount, type = TxnType.TRANSFER, date = today())
        if (from.type == AccountType.FD) db.accounts().withdraw(txn) else db.txns().upsert(txn)
    }
    fun close(fd: AccountWithBalance, received: Long, to: Account) = viewModelScope.launch {
        db.accounts().closeFd(fd.account.id, received, to.id, today())
    }

    companion object {
        val Factory = viewModelFactory { initializer { FdsViewModel(db) } }
    }
}

private sealed interface Action { val fd: AccountWithBalance }
private data class AddMoney(override val fd: AccountWithBalance) : Action
private data class Withdraw(override val fd: AccountWithBalance) : Action
private data class Close(override val fd: AccountWithBalance) : Action


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FdsScreen(onBack: () -> Unit, vm: FdsViewModel = viewModel(factory = FdsViewModel.Factory)) {
    val all by vm.all.collectAsStateWithLifecycle()
    val flows by vm.flows.collectAsStateWithLifecycle()
    val askNotifications = com.lowdevco.fynzo.ui.rememberAskNotifications()
    val fds = all.filter { it.account.type == AccountType.FD }
    val everyday = all.filter { it.account.type.isEveryday }.map { it.account }
    // Saving from a credit card would be borrowing; it can't fund an FD.
    val funding = everyday.filter { it.type != AccountType.CREDIT }
    var viewing by remember { mutableStateOf<AccountWithBalance?>(null) }
    var editing by remember { mutableStateOf<Account?>(null) }
    var deletingFd by remember { mutableStateOf<Account?>(null) }
    var action by remember { mutableStateOf<Action?>(null) }
    val cur = appCurrency
    val today = today()
    val add = { editing = Account(name = "", type = AccountType.FD, openingBalance = 0, currency = cur, startDate = today) }

    Scaffold(
        topBar = { PageHeader("Fixed deposits", onBack, action = "Add", onAction = add) },
    ) { padding ->
        LazyColumn(contentPadding = padding.withDockSpace()) {
            item {
                val open = fds.filter { it.balance > 0 }
                if (fds.isEmpty()) {
                    EmptyPanel("No fixed deposits", "Track interest and maturity. Estimates use quarterly compounding.", com.lowdevco.fynzo.R.drawable.ic_fds, "Add a fixed deposit", add)
                } else Summary("Estimated value today", open.sumOf { fdValue(it.account, flows, today) }, cur)
            }
            items(fds, key = { it.account.id }) { row ->
                val fd = row.account
                val closed = row.balance <= 0
                val value = fdValue(fd, flows, today)
                val cards = all.filter { it.account.securedByFdId == fd.id }.map { it.account.name }
                androidx.compose.material3.Surface(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clickable { viewing = row },
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = com.lowdevco.fynzo.ui.fynzoCardBorder(),
                ) {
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

    viewing?.let { row ->
        val fd = row.account
        val closed = row.balance <= 0
        val value = fdValue(fd, flows, today)
        com.lowdevco.fynzo.ui.FynzoDetailSheet(
            title = fd.name,
            heroValue = if (closed) "Closed" else formatAmount(value, cur),
            heroSubtitle = if (closed) "Fixed deposit closed" else "Estimated value today",
            heroColor = if (closed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
            badge = if (closed) "Closed" else "Fixed Deposit",
            icon = { AccountBadge(fd, 56.dp) },
            details = buildList {
                add("Deposited" to formatAmount(row.balance.coerceAtLeast(0), cur))
                fd.interestRate?.let { add("Interest rate" to "${amountInputText(it.toLong(), "INR")}% p.a.") }
                if (!closed && value > row.balance) add("Interest so far" to "≈ ${formatAmount(value - row.balance, cur)}")
                fd.startDate?.let { add("Start date" to LocalDate.ofEpochDay(it).format(DayFormat)) }
                fd.maturityDate?.let { m ->
                    val atMat = fdValue(fd, flows, m)
                    add("Maturity" to "${LocalDate.ofEpochDay(m).format(DayFormat)} (≈ ${formatAmount(atMat, cur)})")
                }
            },
            onDismiss = { viewing = null },
            onEdit = { viewing = null; editing = fd },
            onDelete = { viewing = null; deletingFd = fd },
            extraActionLabel = if (!closed) "Close FD" else null,
            onExtraAction = if (!closed) ({ viewing = null; action = Close(row) }) else null,
        )
    }

    deletingFd?.let { fd ->
        com.lowdevco.fynzo.ui.FynzoDeleteDialog(
            title = "Delete ${fd.name}?",
            message = "Its record and transfers are removed, so money moved in goes back to the accounts it came from.",
            onDismiss = { deletingFd = null },
            onConfirm = { vm.delete(fd.id); deletingFd = null },
        )
    }

    editing?.let { fd ->
        FdDialog(
            fd = fd,
            isNew = fds.none { it.account.id == fd.id },
            accounts = funding,
            onDismiss = { editing = null },
            onCreate = { newFd, amount, from -> vm.create(newFd, amount, from); if (newFd.maturityDate != null) askNotifications(); editing = null },
            onSave = { vm.save(it); if (it.maturityDate != null) askNotifications(); editing = null },
            onDelete = { vm.delete(fd.id); editing = null },
        )
    }

    when (val a = action) {
        is AddMoney -> MoveMoneyDialog(
            title = "Add to ${a.fd.account.name}", target = a.fd.account, into = true, accounts = funding,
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
    // Interest grows from the funding transfer's date, so its start date is that transfer's; edit it in Transactions.
    val fundedByTransfer = !isNew && fd.openingBalance == 0L
    val valid = name.isNotBlank() && (rateText.isBlank() || rate != null) && datesOk && (!isNew || amount != null)

    com.lowdevco.fynzo.ui.FynzoFormDialog(
        title = if (isNew) "New fixed deposit" else "Edit ${fd.name}",
        confirmLabel = "Save",
        confirmEnabled = valid,
        onDismiss = onDismiss,
        onConfirm = {
            val updated = fd.copy(name = name.trim(), interestRate = rate, startDate = if (fundedByTransfer) fd.startDate else start, maturityDate = maturity)
            if (isNew) onCreate(updated, amount!!, from) else onSave(updated)
        },
        onDelete = if (!isNew) ({ confirmDelete = true }) else null,
    ) {
        OutlinedTextField(name, { name = it }, label = { Text("Name, e.g. SBI FD") }, singleLine = true,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
        if (isNew) {
            OutlinedTextField(
                amountText, { amountText = it },
                label = { Text("Amount deposited") },
                isError = amountText.isNotBlank() && amount == null,
                singleLine = true,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
            DropdownField(
                label = "Paid from",
                options = listOf<Account?>(null) + accounts,
                selected = from,
                optionLabel = { it?.name ?: "Already open (not from a Fynzo account)" },
                onSelect = { from = it },
                optionIcon = { AccountBadge(it) },
            )
        }
        OutlinedTextField(
            rateText, { rateText = it },
            label = { Text("Interest rate, % a year") },
            isError = rateText.isNotBlank() && rate == null,
            singleLine = true,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
        if (fundedByTransfer) Text("Starts ${LocalDate.ofEpochDay(start).format(DayFormat)}. To change it, edit the \"New FD\" transfer in Transactions.",
            style = MaterialTheme.typography.bodySmall)
        else DateField("Start", start, { if (it != null) start = it })
        DateField("Maturity", maturity, { maturity = it }, allowClear = true)
        if (!datesOk) Text("Maturity must be after the start date.", color = MaterialTheme.colorScheme.error)
    }

    if (confirmDelete) {
        com.lowdevco.fynzo.ui.FynzoDeleteDialog(
            title = "Delete ${fd.name}?",
            message = "Its record and transfers are removed, so money moved in goes back to the accounts it came from. To record the FD ending, use Close FD instead.",
            onDismiss = { confirmDelete = false },
            onConfirm = onDelete,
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
    com.lowdevco.fynzo.ui.FynzoFormDialog(
        title = "Close ${fd.account.name}",
        confirmLabel = "Close FD",
        confirmEnabled = received != null && to != null,
        onDismiss = onDismiss,
        onConfirm = { onClose(received!!, to!!) },
    ) {
        OutlinedTextField(
            receivedText, { receivedText = it },
            label = { Text("Amount the bank paid") },
            isError = received == null,
            supportingText = { Text("Estimate ${formatAmount(estimate, cur)}. Use the exact figure from your bank.") },
            singleLine = true,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
        DropdownField("Paid into", accounts, to, { it?.name ?: "Choose account" }, { to = it }, optionIcon = { AccountBadge(it) })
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
}

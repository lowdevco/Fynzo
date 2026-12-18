package com.lowdevco.fynzo.ui.accounts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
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
import com.lowdevco.fynzo.data.Account
import com.lowdevco.fynzo.data.FynzoDatabase
import com.lowdevco.fynzo.data.cardStatus
import com.lowdevco.fynzo.data.isEveryday
import com.lowdevco.fynzo.ui.DropdownField
import com.lowdevco.fynzo.ui.rememberAskNotifications
import com.lowdevco.fynzo.data.dueLabel
import com.lowdevco.fynzo.ui.DayFormat
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import com.lowdevco.fynzo.data.AccountType
import com.lowdevco.fynzo.data.amountInputText
import com.lowdevco.fynzo.data.formatAmount
import com.lowdevco.fynzo.data.now
import com.lowdevco.fynzo.data.parseAmount
import com.lowdevco.fynzo.db
import com.lowdevco.fynzo.ui.appCurrency
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AccountsViewModel(private val db: FynzoDatabase) : ViewModel() {
    private val dao = db.accounts()
    /** All accounts, jars and FDs included: cards need FD balances for FD-backed limits. */
    val all = dao.observeWithBalance()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    // Enough history to cover any card's current statement cycle.
    val recent = db.txns().observe(LocalDate.now().toEpochDay() - 62, LocalDate.now().toEpochDay(), null, null)
        .map { rows -> rows.map { it.txn } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun save(account: Account) = viewModelScope.launch { dao.upsert(account.copy(updatedAt = now())) }
    fun delete(id: String) = viewModelScope.launch { dao.delete(id) }

    companion object {
        val Factory = viewModelFactory { initializer { AccountsViewModel(db) } }
    }
}

val AccountType.label: String
    get() = when (this) {
        AccountType.CHECKING -> "Checking"
        AccountType.SAVINGS -> "Savings"
        AccountType.CREDIT -> "Credit card"
        AccountType.CASH -> "Cash"
        AccountType.FD -> "Fixed deposit"
        AccountType.GOAL -> "Savings jar"
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsScreen(vm: AccountsViewModel = viewModel(factory = AccountsViewModel.Factory)) {
    val all by vm.all.collectAsStateWithLifecycle()
    // Savings jars and FDs have their own screens under More.
    val accounts = all.filter { it.account.type.isEveryday }
    val fds = all.filter { it.account.type == AccountType.FD }
    val askNotifications = rememberAskNotifications()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val today = LocalDate.now().toEpochDay()
    var editing by remember { mutableStateOf<Account?>(null) }
    val currency = appCurrency

    Scaffold(
        topBar = { TopAppBar(title = { Text("Accounts") }) },
        floatingActionButton = {
            FloatingActionButton(onClick = { editing = Account(name = "", type = AccountType.CASH, openingBalance = 0, currency = currency) }) {
                Icon(Icons.Filled.Add, contentDescription = "Add account")
            }
        },
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            item {
                Card(Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Total balance", style = MaterialTheme.typography.labelLarge)
                        Text(formatAmount(accounts.sumOf { it.balance }, appCurrency), style = MaterialTheme.typography.headlineMedium)
                    }
                }
            }
            if (accounts.isEmpty()) {
                item { Text("No accounts yet. Tap + to add one.", Modifier.padding(16.dp)) }
            }
            items(accounts, key = { it.account.id }) { row ->
                val (account, balance) = row
                ListItem(
                    headlineContent = { Text(account.name) },
                    supportingContent = {
                        if (account.type != AccountType.CREDIT) Text(account.type.label) else {
                            val card = cardStatus(row, recent, today, fds.find { it.account.id == account.securedByFdId }?.balance)
                            val due = card.dueDate?.let { d ->
                                if (card.owed > 0) "Pay ${formatAmount(card.owed, account.currency)} by ${LocalDate.ofEpochDay(d).format(DayFormat)} (${dueLabel(d, today)})"
                                else "Nothing to pay"
                            }
                            Text(
                                listOfNotNull(
                                    "Credit card · ${formatAmount(card.cycleSpend, account.currency)} spent this cycle",
                                    card.limit?.let { limit ->
                                        val avail = card.available!!
                                        (if (avail < 0) "Over limit by ${formatAmount(-avail, account.currency)}" else "${formatAmount(avail, account.currency)} available") +
                                            " of ${formatAmount(limit, account.currency)} (${card.usedPercent ?: 0}% used)"
                                    },
                                    due ?: "Add the due day to get reminders",
                                ).joinToString("\n"),
                                color = if ((card.available ?: 0) < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    trailingContent = {
                        Text(
                            formatAmount(balance, account.currency),
                            color = if (balance < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        )
                    },
                    modifier = Modifier.clickable { editing = account },
                )
            }
        }
    }

    editing?.let { account ->
        AccountDialog(
            account = account,
            isNew = accounts.none { it.account.id == account.id },
            fds = fds.map { it.account },
            onDismiss = { editing = null },
            onSave = {
                vm.save(it)
                if (it.dueDay != null) askNotifications()
                editing = null
            },
            onDelete = { vm.delete(account.id); editing = null },
        )
    }
}

@Composable
private fun AccountDialog(
    account: Account,
    isNew: Boolean,
    fds: List<Account>,
    onDismiss: () -> Unit,
    onSave: (Account) -> Unit,
    onDelete: () -> Unit,
) {
    var name by remember { mutableStateOf(account.name) }
    var limitText by remember { mutableStateOf(account.creditLimit?.let { amountInputText(it, account.currency) } ?: "") }
    var fdId by remember { mutableStateOf(account.securedByFdId) }
    var percentText by remember { mutableStateOf((account.fdLimitPercent ?: 90).toString()) }
    var type by remember { mutableStateOf(account.type) }
    // Credit cards: user types what they owe as a positive number; stored negative.
    val sign = if (type == AccountType.CREDIT) -1 else 1
    var opening by remember {
        mutableStateOf(if (isNew) "" else amountInputText(account.openingBalance * (if (account.type == AccountType.CREDIT) -1 else 1), account.currency))
    }
    var statementDay by remember { mutableStateOf(account.statementDay?.toString() ?: "") }
    var dueDay by remember { mutableStateOf(account.dueDay?.toString() ?: "") }
    var confirmDelete by remember { mutableStateOf(false) }
    val parsed = if (opening.isBlank()) 0L else parseAmount(opening, account.currency)
    fun day(text: String) = text.toIntOrNull()?.takeIf { it in 1..31 }
    val limit = if (limitText.isBlank()) null else parseAmount(limitText, account.currency)?.takeIf { it > 0 }
    val percent = percentText.toIntOrNull()?.takeIf { it in 1..100 }
    val fd = fds.find { it.id == fdId }
    val daysOk = type != AccountType.CREDIT ||
        ((statementDay.isBlank() || day(statementDay) != null) && (dueDay.isBlank() || day(dueDay) != null) &&
            (if (fd != null) percent != null else limitText.isBlank() || limit != null))

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "New account" else "Edit account") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AccountType.entries.filter { it.isEveryday }.forEach {
                        FilterChip(selected = type == it, onClick = { type = it }, label = { Text(it.label) })
                    }
                }
                OutlinedTextField(
                    opening, { opening = it },
                    label = { Text(if (type == AccountType.CREDIT) "Amount owed now" else "Opening balance") },
                    isError = parsed == null,
                    supportingText = if (parsed == null) ({ Text("Enter a number, max 2 decimals") }) else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                if (type == AccountType.CREDIT) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            statementDay, { statementDay = it.filter(Char::isDigit).take(2) },
                            label = { Text("Statement day") },
                            isError = statementDay.isNotBlank() && day(statementDay) == null,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            dueDay, { dueDay = it.filter(Char::isDigit).take(2) },
                            label = { Text("Due day") },
                            isError = dueDay.isNotBlank() && day(dueDay) == null,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    DropdownField(
                        label = "Limit backed by an FD?",
                        options = listOf<Account?>(null) + fds,
                        selected = fd,
                        optionLabel = { it?.name ?: "No, fixed limit" },
                        onSelect = { fdId = it?.id },
                    )
                    if (fd == null) {
                        OutlinedTextField(
                            limitText, { limitText = it },
                            label = { Text("Total credit limit") },
                            isError = limitText.isNotBlank() && limit == null,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        )
                    } else {
                        OutlinedTextField(
                            percentText, { percentText = it.filter(Char::isDigit).take(3) },
                            label = { Text("Limit as % of the FD") },
                            isError = percent == null,
                            supportingText = { Text("Banks usually give 80-90% of the FD amount") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                    }
                    Text(
                        "Days are day of the month (1-31). Pay the card with a Transfer from your bank so it isn't counted as spending twice.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!isNew) {
                    TextButton(onClick = { confirmDelete = true }) {
                        Text("Delete account", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && parsed != null && daysOk,
                onClick = {
                    val credit = type == AccountType.CREDIT
                    onSave(
                        account.copy(
                            name = name.trim(), type = type, openingBalance = parsed!! * sign,
                            statementDay = if (credit) day(statementDay) else null,
                            dueDay = if (credit) day(dueDay) else null,
                            creditLimit = if (credit && fd == null) limit else null,
                            securedByFdId = if (credit) fd?.id else null,
                            fdLimitPercent = if (credit && fd != null) percent else null,
                        )
                    )
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${account.name}?") },
            text = { Text("All transactions in this account will be deleted too.") },
            confirmButton = {
                TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

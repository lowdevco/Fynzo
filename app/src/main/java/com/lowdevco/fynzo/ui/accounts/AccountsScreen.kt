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
import com.lowdevco.fynzo.data.AccountDao
import com.lowdevco.fynzo.data.AccountType
import com.lowdevco.fynzo.data.amountInputText
import com.lowdevco.fynzo.data.formatAmount
import com.lowdevco.fynzo.data.now
import com.lowdevco.fynzo.data.parseAmount
import com.lowdevco.fynzo.db
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AccountsViewModel(private val dao: AccountDao) : ViewModel() {
    val accounts = dao.observeWithBalance()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun save(account: Account) = viewModelScope.launch { dao.upsert(account.copy(updatedAt = now())) }
    fun delete(id: String) = viewModelScope.launch { dao.delete(id) }

    companion object {
        val Factory = viewModelFactory { initializer { AccountsViewModel(db.accounts()) } }
    }
}

val AccountType.label: String
    get() = when (this) {
        AccountType.CHECKING -> "Checking"
        AccountType.SAVINGS -> "Savings"
        AccountType.CREDIT -> "Credit card"
        AccountType.CASH -> "Cash"
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsScreen(vm: AccountsViewModel = viewModel(factory = AccountsViewModel.Factory)) {
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Account?>(null) }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Accounts") }) },
        floatingActionButton = {
            FloatingActionButton(onClick = { editing = Account(name = "", type = AccountType.CASH, openingBalance = 0) }) {
                Icon(Icons.Filled.Add, contentDescription = "Add account")
            }
        },
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            item {
                Card(Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Total balance", style = MaterialTheme.typography.labelLarge)
                        // shortcut: assumes every account uses INR; revisit when multi-currency lands.
                        Text(formatAmount(accounts.sumOf { it.balance }, "INR"), style = MaterialTheme.typography.headlineMedium)
                    }
                }
            }
            if (accounts.isEmpty()) {
                item { Text("No accounts yet. Tap + to add one.", Modifier.padding(16.dp)) }
            }
            items(accounts, key = { it.account.id }) { (account, balance) ->
                ListItem(
                    headlineContent = { Text(account.name) },
                    supportingContent = { Text(account.type.label) },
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
            onDismiss = { editing = null },
            onSave = { vm.save(it); editing = null },
            onDelete = { vm.delete(account.id); editing = null },
        )
    }
}

@Composable
private fun AccountDialog(
    account: Account,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (Account) -> Unit,
    onDelete: () -> Unit,
) {
    var name by remember { mutableStateOf(account.name) }
    var type by remember { mutableStateOf(account.type) }
    // Credit cards: user types what they owe as a positive number; stored negative.
    val sign = if (type == AccountType.CREDIT) -1 else 1
    var opening by remember {
        mutableStateOf(if (isNew) "" else amountInputText(account.openingBalance * (if (account.type == AccountType.CREDIT) -1 else 1), account.currency))
    }
    var confirmDelete by remember { mutableStateOf(false) }
    val parsed = if (opening.isBlank()) 0L else parseAmount(opening, account.currency)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "New account" else "Edit account") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AccountType.entries.forEach {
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
                if (!isNew) {
                    TextButton(onClick = { confirmDelete = true }) {
                        Text("Delete account", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && parsed != null,
                onClick = { onSave(account.copy(name = name.trim(), type = type, openingBalance = parsed!! * sign)) },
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

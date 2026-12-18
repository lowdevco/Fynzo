package com.lowdevco.fynzo.ui.jars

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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import com.lowdevco.fynzo.data.formatAmount
import com.lowdevco.fynzo.data.isEveryday
import com.lowdevco.fynzo.data.now
import com.lowdevco.fynzo.data.parseAmount
import com.lowdevco.fynzo.db
import com.lowdevco.fynzo.ui.DateField
import com.lowdevco.fynzo.ui.DayFormat
import com.lowdevco.fynzo.ui.MoveMoneyDialog
import com.lowdevco.fynzo.ui.appCurrency
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

class JarsViewModel(private val db: FynzoDatabase) : ViewModel() {
    val all = db.accounts().observeWithBalance().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun save(jar: Account) = viewModelScope.launch { db.accounts().upsert(jar.copy(updatedAt = now())) }
    fun delete(id: String) = viewModelScope.launch { db.accounts().delete(id) }

    /** A transfer between a jar and an everyday account, dated today. */
    fun move(from: Account, to: Account, amount: Long) = viewModelScope.launch {
        db.txns().upsert(Txn(accountId = from.id, toAccountId = to.id, amount = amount, type = TxnType.TRANSFER, date = LocalDate.now().toEpochDay()))
    }

    companion object {
        val Factory = viewModelFactory { initializer { JarsViewModel(db) } }
    }
}

private sealed interface Move { val jar: AccountWithBalance }
private data class AddTo(override val jar: AccountWithBalance) : Move
private data class TakeOut(override val jar: AccountWithBalance) : Move

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JarsScreen(onBack: () -> Unit, vm: JarsViewModel = viewModel(factory = JarsViewModel.Factory)) {
    val all by vm.all.collectAsStateWithLifecycle()
    val jars = all.filter { it.account.type == AccountType.GOAL }
    val everyday = all.filter { it.account.type.isEveryday }.map { it.account }
    var editing by remember { mutableStateOf<Account?>(null) }
    var moving by remember { mutableStateOf<Move?>(null) }
    val cur = appCurrency

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Savings Jars") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { editing = Account(name = "", type = AccountType.GOAL, openingBalance = 0, currency = cur) }) {
                Icon(Icons.Filled.Add, contentDescription = "Add savings jar")
            }
        },
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            item {
                Text(
                    if (jars.isEmpty()) "Set money aside for a phone, a trip or an emergency fund. Moving money into a jar takes it out of your spendable balance; take it out any time."
                    else "In jars: ${formatAmount(jars.sumOf { it.balance }, cur)}",
                    Modifier.padding(16.dp),
                    style = if (jars.isEmpty()) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleMedium,
                )
            }
            items(jars, key = { it.account.id }) { row -> JarCard(row, { editing = row.account }, { moving = AddTo(row) }, { moving = TakeOut(row) }) }
        }
    }

    editing?.let { jar ->
        JarDialog(
            jar = jar,
            isNew = jars.none { it.account.id == jar.id },
            onDismiss = { editing = null },
            onSave = { vm.save(it); editing = null },
            onDelete = { vm.delete(jar.id); editing = null },
        )
    }

    moving?.let { m ->
        val jar = m.jar.account
        MoveMoneyDialog(
            title = if (m is AddTo) "Add to ${jar.name}" else "Take out of ${jar.name}",
            target = jar,
            into = m is AddTo,
            accounts = everyday,
            max = if (m is TakeOut) m.jar.balance else null,
            onDismiss = { moving = null },
            onMove = { amount, account ->
                if (m is AddTo) vm.move(account, jar, amount) else vm.move(jar, account, amount)
                moving = null
            },
        )
    }
}

@Composable
private fun JarCard(row: AccountWithBalance, onEdit: () -> Unit, onAdd: () -> Unit, onTakeOut: () -> Unit) {
    val (jar, saved) = row
    val cur = appCurrency
    val target = jar.targetAmount
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clickable(onClick = onEdit)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row {
                Text(jar.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(formatAmount(saved, cur), style = MaterialTheme.typography.titleMedium)
            }
            if (target != null && target > 0) {
                val percent = (saved * 100 / target).coerceIn(0, 100)
                LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
                Text(
                    buildString {
                        append("$percent% of ${formatAmount(target, cur)}")
                        append(if (saved >= target) " · Goal reached" else " · ${formatAmount(target - saved, cur)} to go")
                        jar.deadline?.let { append(" · by ${LocalDate.ofEpochDay(it).format(DayFormat)}") }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onAdd) { Text("Add money") }
                OutlinedButton(onClick = onTakeOut, enabled = saved > 0) { Text("Take out") }
            }
        }
    }
}

@Composable
private fun JarDialog(jar: Account, isNew: Boolean, onDismiss: () -> Unit, onSave: (Account) -> Unit, onDelete: () -> Unit) {
    val cur = appCurrency
    var name by remember { mutableStateOf(jar.name) }
    var targetText by remember { mutableStateOf(jar.targetAmount?.let { amountInputText(it, cur) } ?: "") }
    var startText by remember { mutableStateOf(if (isNew) "" else amountInputText(jar.openingBalance, cur)) }
    var deadline by remember { mutableStateOf(jar.deadline) }
    var confirmDelete by remember { mutableStateOf(false) }
    val target = if (targetText.isBlank()) null else parseAmount(targetText, cur)?.takeIf { it > 0 }
    val start = if (startText.isBlank()) 0L else parseAmount(startText, cur)?.takeIf { it >= 0 }
    val valid = name.isNotBlank() && (targetText.isBlank() || target != null) && start != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "New savings jar" else "Edit ${jar.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name, e.g. Emergency fund") }, singleLine = true)
                OutlinedTextField(
                    targetText, { targetText = it },
                    label = { Text("Target (optional)") },
                    isError = targetText.isNotBlank() && target == null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    startText, { startText = it },
                    label = { Text("Already saved elsewhere (optional)") },
                    isError = start == null,
                    supportingText = { Text("Money not in any Fynzo account. To move money from an account, use Add money.") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                DateField("Deadline", deadline, { deadline = it }, allowClear = true)
                if (!isNew) TextButton(onClick = { confirmDelete = true }) { Text("Delete jar", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onSave(jar.copy(name = name.trim(), targetAmount = target, openingBalance = start!!, deadline = deadline)) }) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${jar.name}?") },
            text = { Text("Money you moved into this jar goes back to the accounts it came from.") },
            confirmButton = { TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

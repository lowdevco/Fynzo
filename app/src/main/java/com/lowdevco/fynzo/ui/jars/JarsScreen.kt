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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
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
        val txn = Txn(accountId = from.id, toAccountId = to.id, amount = amount, type = TxnType.TRANSFER, date = LocalDate.now().toEpochDay())
        if (from.type == AccountType.GOAL) db.accounts().withdraw(txn) else db.txns().upsert(txn)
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
    val askNotifications = com.lowdevco.fynzo.ui.rememberAskNotifications()
    val jars = all.filter { it.account.type == AccountType.GOAL }
    val everyday = all.filter { it.account.type.isEveryday }.map { it.account }
    var viewing by remember { mutableStateOf<AccountWithBalance?>(null) }
    var editing by remember { mutableStateOf<Account?>(null) }
    var deletingJar by remember { mutableStateOf<Account?>(null) }
    var moving by remember { mutableStateOf<Move?>(null) }
    val cur = appCurrency
    val add = { editing = Account(name = "", type = AccountType.GOAL, openingBalance = 0, currency = cur) }

    Scaffold(
        topBar = { PageHeader("Savings Jars", onBack, action = "Add", onAction = add) },
    ) { padding ->
        LazyColumn(contentPadding = padding.withDockSpace()) {
            item {
                if (jars.isEmpty()) {
                    EmptyPanel("Start a savings jar", "Set a goal and fill it over time. Money in jars stays separate from your spending balance.", com.lowdevco.fynzo.R.drawable.ic_jars, "Create a jar", add)
                } else Summary("Saved in jars", jars.sumOf { it.balance }, cur)
            }
            items(jars, key = { it.account.id }) { row -> JarCard(row, { viewing = row }, { moving = AddTo(row) }, { moving = TakeOut(row) }) }
        }
    }

    viewing?.let { row ->
        val jar = row.account
        val saved = row.balance
        val target = jar.targetAmount
        com.lowdevco.fynzo.ui.FynzoDetailSheet(
            title = jar.name,
            heroValue = formatAmount(saved, cur),
            heroSubtitle = target?.takeIf { it > 0 }?.let { t ->
                val pct = (saved * 100.0 / t).toInt().coerceIn(0, 100)
                "$pct% of ${formatAmount(t, cur)}"
            } ?: "Savings jar",
            heroColor = MaterialTheme.colorScheme.primary,
            badge = "Savings Jar",
            icon = { com.lowdevco.fynzo.ui.AccountBadge(jar, 56.dp) },
            details = buildList {
                add("Saved" to formatAmount(saved, cur))
                target?.takeIf { it > 0 }?.let {
                    add("Goal" to formatAmount(it, cur))
                    add("Remaining" to if (saved >= it) "Goal reached" else formatAmount(it - saved, cur))
                }
                jar.deadline?.let { add("Deadline" to LocalDate.ofEpochDay(it).format(DayFormat)) }
            },
            onDismiss = { viewing = null },
            onEdit = { viewing = null; editing = jar },
            onDelete = { viewing = null; deletingJar = jar },
            extraActionLabel = "Add money",
            onExtraAction = { viewing = null; moving = AddTo(row) },
        )
    }

    deletingJar?.let { jar ->
        com.lowdevco.fynzo.ui.FynzoDeleteDialog(
            title = "Delete ${jar.name}?",
            message = "Transfers in and out are deleted, so money moved in goes back to its accounts and money taken out is undone there. Its starting amount leaves Net worth.",
            onDismiss = { deletingJar = null },
            onConfirm = { vm.delete(jar.id); deletingJar = null },
        )
    }

    editing?.let { jar ->
        JarDialog(
            jar = jar,
            isNew = jars.none { it.account.id == jar.id },
            onDismiss = { editing = null },
            onSave = { vm.save(it); if (it.deadline != null || it.targetAmount != null) askNotifications(); editing = null },
            onDelete = { vm.delete(jar.id); editing = null },
        )
    }

    moving?.let { m ->
        val jar = m.jar.account
        MoveMoneyDialog(
            title = if (m is AddTo) "Add to ${jar.name}" else "Take out of ${jar.name}",
            target = jar,
            into = m is AddTo,
            accounts = if (m is AddTo) everyday.filter { it.type != AccountType.CREDIT } else everyday, // no saving on credit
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
    androidx.compose.material3.Surface(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clickable(onClick = onEdit),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = com.lowdevco.fynzo.ui.fynzoCardBorder(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row {
                Text(jar.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(formatAmount(saved, cur), style = MaterialTheme.typography.titleMedium)
            }
            if (target != null && target > 0) {
                val percent = (saved * 100.0 / target).toInt().coerceIn(0, 100)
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

    com.lowdevco.fynzo.ui.FynzoFormDialog(
        title = if (isNew) "New savings jar" else "Edit ${jar.name}",
        confirmLabel = "Save",
        confirmEnabled = valid,
        onDismiss = onDismiss,
        onConfirm = { onSave(jar.copy(name = name.trim(), targetAmount = target, openingBalance = start!!, deadline = deadline)) },
        onDelete = if (!isNew) ({ confirmDelete = true }) else null,
    ) {
        OutlinedTextField(name, { name = it }, label = { Text("Name, e.g. Emergency fund") }, singleLine = true,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            targetText, { targetText = it },
            label = { Text("Target (optional)") },
            isError = targetText.isNotBlank() && target == null,
            singleLine = true,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            startText, { startText = it },
            label = { Text("Already saved elsewhere (optional)") },
            isError = start == null,
            supportingText = { Text("Money not in any Fynzo account. To move money from an account, use Add money.") },
            singleLine = true,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
        DateField("Deadline", deadline, { deadline = it }, allowClear = true)
    }

    if (confirmDelete) {
        com.lowdevco.fynzo.ui.FynzoDeleteDialog(
            title = "Delete ${jar.name}?",
            message = "Transfers in and out are deleted, so money moved in goes back to its accounts and money taken out is undone there. Its starting amount leaves Net worth.",
            onDismiss = { confirmDelete = false },
            onConfirm = onDelete,
        )
    }
}

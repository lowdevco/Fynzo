package com.lowdevco.fynzo.ui.subscriptions

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.lowdevco.fynzo.data.Cycle
import com.lowdevco.fynzo.data.FynzoDatabase
import com.lowdevco.fynzo.data.Subscription
import com.lowdevco.fynzo.data.TxnType
import com.lowdevco.fynzo.data.emiInstallment
import com.lowdevco.fynzo.data.emiProgress
import com.lowdevco.fynzo.data.amountInputText
import com.lowdevco.fynzo.data.dueLabel
import com.lowdevco.fynzo.data.formatAmount
import com.lowdevco.fynzo.data.monthlyCost
import com.lowdevco.fynzo.data.nextDue
import com.lowdevco.fynzo.data.now
import com.lowdevco.fynzo.data.parseAmount
import com.lowdevco.fynzo.db
import com.lowdevco.fynzo.data.isEveryday
import com.lowdevco.fynzo.ui.appCurrency
import com.lowdevco.fynzo.ui.DateField
import com.lowdevco.fynzo.ui.DayFormat
import com.lowdevco.fynzo.ui.DropdownField
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate


class SubscriptionsViewModel(private val db: FynzoDatabase) : ViewModel() {
    val subscriptions = db.subscriptions().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val accounts = db.accounts().observeWithBalance().map { list -> list.map { it.account }.filter { it.type.isEveryday } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun save(s: Subscription) = viewModelScope.launch { db.subscriptions().upsert(s.copy(updatedAt = now())) }
    fun delete(id: String) = viewModelScope.launch { db.subscriptions().softDelete(id) }
    fun pay(s: Subscription) = viewModelScope.launch { db.subscriptions().pay(s, LocalDate.now().toEpochDay()) }

    companion object {
        val Factory = viewModelFactory { initializer { SubscriptionsViewModel(db) } }
    }
}

private val Cycle.label get() = when (this) {
    Cycle.WEEKLY -> "Weekly"
    Cycle.MONTHLY -> "Monthly"
    Cycle.YEARLY -> "Yearly"
}


/** What a recurring entry is, from its fields: EMIs count down, income is money in. */
private enum class Kind(val label: String) { BILL("Bill"), INCOME("Income"), EMI("EMI / loan") }

private val Subscription.kind get() = when {
    type == TxnType.INCOME -> Kind.INCOME
    remaining != null -> Kind.EMI
    else -> Kind.BILL
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubscriptionsScreen(onBack: () -> Unit, vm: SubscriptionsViewModel = viewModel(factory = SubscriptionsViewModel.Factory)) {
    val subs by vm.subscriptions.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Subscription?>(null) }
    var paying by remember { mutableStateOf<Subscription?>(null) }
    val today = LocalDate.now().toEpochDay()
    val active = subs.filter { (it.remaining ?: 1) > 0 }

    // Android 13+ needs permission for the "due tomorrow" reminders; ask once there's something to remind about.
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(subs.isNotEmpty()) {
        if (subs.isNotEmpty() && Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Recurring") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = {
                editing = Subscription(
                    name = "", amount = 0, cycle = Cycle.MONTHLY,
                    nextDueDate = today, accountId = accounts.firstOrNull()?.id,
                )
            }) { Icon(Icons.Filled.Add, contentDescription = "Add recurring entry") }
        },
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            if (subs.isEmpty()) {
                item {
                    Text(
                        "Nothing yet. Tap + to add bills (rent, Netflix), income (salary) or EMIs. " +
                            "Fynzo reminds you the day before, or adds them for you on the date.",
                        Modifier.padding(16.dp),
                    )
                }
            } else {
                item {
                    val bills = active.filter { it.type == TxnType.EXPENSE }.sumOf { monthlyCost(it.amount, it.cycle) }
                    val income = active.filter { it.type == TxnType.INCOME }.sumOf { monthlyCost(it.amount, it.cycle) }
                    Column(Modifier.padding(16.dp)) {
                        Text("Bills & EMIs: about ${formatAmount(bills, appCurrency)} per month", style = MaterialTheme.typography.titleMedium)
                        if (income > 0) Text("Income: about ${formatAmount(income, appCurrency)} per month", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
            items(subs, key = { it.id }) { s ->
                val done = s.remaining == 0
                val overdue = !done && s.nextDueDate < today
                val details = buildList {
                    add("${s.kind.label} · ${formatAmount(s.amount, appCurrency)} ${s.cycle.label.lowercase()}")
                    emiProgress(s)?.let { p ->
                        add(
                            listOfNotNull(
                                if (p.paid != null) "Paid ${p.paid} of ${p.total}" else "${p.left} left",
                                p.repaid?.let { "${formatAmount(it, appCurrency)} repaid" },
                                "${formatAmount(p.outstanding, appCurrency)} left".takeIf { !done },
                            ).joinToString(" · ")
                        )
                    }
                    add(if (done) "Paid off" else "${LocalDate.ofEpochDay(s.nextDueDate).format(DayFormat)} (${dueLabel(s.nextDueDate, today)})")
                    if (s.autoAdd && !done) add("Added automatically")
                }
                ListItem(
                    headlineContent = { Text(s.name) },
                    supportingContent = {
                        Text(
                            details.joinToString("\n"),
                            color = if (overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    trailingContent = {
                        if (!done) FilledTonalButton(onClick = { paying = s }) { Text(if (s.type == TxnType.INCOME) "Received" else "Paid") }
                    },
                    modifier = Modifier.clickable { editing = s },
                )
            }
        }
    }

    editing?.let { s ->
        SubscriptionDialog(
            subscription = s,
            isNew = subs.none { it.id == s.id },
            accounts = accounts,
            onDismiss = { editing = null },
            onSave = { vm.save(it); editing = null },
            onDelete = { vm.delete(s.id); editing = null },
        )
    }

    paying?.let { s ->
        val account = accounts.find { it.id == s.accountId }
        val income = s.type == TxnType.INCOME
        val next = LocalDate.ofEpochDay(nextDue(s.nextDueDate, s.cycle)).format(DayFormat)
        val after = if (s.remaining == 1) "This is the last EMI." else "The next date moves to $next."
        AlertDialog(
            onDismissRequest = { paying = null },
            title = { Text(if (income) "Mark ${s.name} as received?" else "Mark ${s.name} as paid?") },
            text = {
                Text(
                    if (account != null) {
                        "Adds ${formatAmount(s.amount, appCurrency)} ${if (income) "income to" else "expense from"} ${account.name} today. $after"
                    } else {
                        "No transaction is added because no account is set. $after"
                    }
                )
            },
            confirmButton = { TextButton(onClick = { vm.pay(s); paying = null }) { Text(if (income) "Mark received" else "Mark paid") } },
            dismissButton = { TextButton(onClick = { paying = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SubscriptionDialog(
    subscription: Subscription,
    isNew: Boolean,
    accounts: List<Account>,
    onDismiss: () -> Unit,
    onSave: (Subscription) -> Unit,
    onDelete: () -> Unit,
) {
    var kind by remember { mutableStateOf(subscription.kind) }
    var name by remember { mutableStateOf(subscription.name) }
    val cur = appCurrency
    var amountText by remember { mutableStateOf(if (isNew) "" else amountInputText(subscription.amount, cur)) }
    // EMIs: tenure and how many are paid. New EMI: total to repay / tenure. Existing EMI: monthly amount.
    // EMIs saved before tenure existed start as "tenure = payments left, none paid".
    var tenureText by remember { mutableStateOf((subscription.totalPayments ?: subscription.remaining)?.toString() ?: "") }
    var paidText by remember {
        mutableStateOf(subscription.totalPayments?.let { t -> subscription.remaining?.let { (t - it).toString() } } ?: "0")
    }
    var cycle by remember { mutableStateOf(subscription.cycle) }
    var due by remember { mutableStateOf(subscription.nextDueDate) }
    var accountId by remember { mutableStateOf(subscription.accountId) }
    var autoAdd by remember { mutableStateOf(subscription.autoAdd) }
    var confirmDelete by remember { mutableStateOf(false) }
    val amount = parseAmount(amountText, cur)?.takeIf { it > 0 }
    val tenure = tenureText.toIntOrNull()?.takeIf { it in 1..600 }
    // A new EMI must have at least one payment left; an existing one may be fully paid.
    val paid = paidText.toIntOrNull()?.takeIf { p -> tenure != null && p in 0..(if (isNew) tenure - 1 else tenure) }
    val emi = kind == Kind.EMI
    val newEmi = emi && isNew
    val installment = if (newEmi) amount?.let { a -> tenure?.let { emiInstallment(a, it) } } else amount
    val left = if (tenure != null && paid != null) tenure - paid else null
    val valid = name.isNotBlank() && installment != null && installment > 0 && (!emi || left != null)
    val today = java.time.LocalDate.now().toEpochDay()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "New recurring entry" else "Edit ${subscription.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (isNew) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Kind.entries.forEach { FilterChip(kind == it, { kind = it }, label = { Text(it.label) }) }
                    }
                }
                OutlinedTextField(name, { name = it }, label = { Text(if (emi) "Loan name, e.g. Phone EMI" else "Name") }, singleLine = true)
                OutlinedTextField(
                    amountText, { amountText = it },
                    label = { Text(if (newEmi) "Total amount to repay" else if (emi) "Monthly EMI" else "Amount") },
                    isError = amountText.isNotBlank() && amount == null,
                    supportingText = if (amountText.isNotBlank() && amount == null) ({ Text("Enter an amount above 0, max 2 decimals") }) else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                if (emi) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            tenureText, { tenureText = it.filter(Char::isDigit).take(3) },
                            label = { Text("Total EMIs") },
                            isError = tenureText.isNotBlank() && tenure == null,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            paidText, { paidText = it.filter(Char::isDigit).take(3) },
                            label = { Text("EMIs paid") },
                            isError = paidText.isNotBlank() && tenure != null && paid == null,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (installment != null && tenure != null && paid != null && left != null) {
                        Text(
                            "${formatAmount(installment, cur)} per month · $paid of $tenure paid · " +
                                "${formatAmount(installment * paid, cur)} repaid · ${formatAmount(installment * left, cur)} left",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else if (tenure != null && paidText.isNotBlank() && paid == null) {
                        Text("EMIs paid must be less than the tenure.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Cycle.entries.forEach { FilterChip(cycle == it, { cycle = it }, label = { Text(it.label) }) }
                    }
                }
                DateField(if (emi) "Next EMI date" else "Next date", due, { if (it != null) due = it })
                if (emi && due < today) {
                    // Avoids double-counting an ongoing loan: past EMIs belong in "EMIs paid", not as new payments.
                    Text(
                        "This date has passed. If you already paid it, count it in EMIs paid and pick the next unpaid date" +
                            (if (autoAdd) "; otherwise auto-add records it as a new payment now." else "."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                DropdownField(
                    label = if (kind == Kind.INCOME) "Received in" else "Paid from",
                    options = listOf<Account?>(null) + accounts,
                    selected = accounts.find { it.id == accountId },
                    optionLabel = { it?.name ?: "No account (don't record transactions)" },
                    onSelect = { accountId = it?.id },
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Add automatically on the date", Modifier.weight(1f))
                    Switch(checked = autoAdd && accountId != null, onCheckedChange = { autoAdd = it }, enabled = accountId != null)
                }
                if (!isNew) {
                    TextButton(onClick = { confirmDelete = true }) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    onSave(
                        subscription.copy(
                            name = name.trim(),
                            amount = installment!!,
                            cycle = if (emi) Cycle.MONTHLY else cycle,
                            nextDueDate = due,
                            accountId = accountId,
                            type = if (kind == Kind.INCOME) TxnType.INCOME else TxnType.EXPENSE,
                            remaining = if (emi) left else null,
                            totalPayments = if (emi) tenure else null,
                            autoAdd = autoAdd && accountId != null,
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
            title = { Text("Delete ${subscription.name}?") },
            text = { Text("Past payments stay in your transactions.") },
            confirmButton = {
                TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

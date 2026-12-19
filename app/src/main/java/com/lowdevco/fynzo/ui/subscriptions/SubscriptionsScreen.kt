package com.lowdevco.fynzo.ui.subscriptions

import com.lowdevco.fynzo.data.dueAmount
import com.lowdevco.fynzo.data.scheduleDay
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import com.lowdevco.fynzo.ui.Segments
import com.lowdevco.fynzo.ui.RecordRow
import androidx.compose.material3.Switch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.lowdevco.fynzo.ui.PageHeader
import com.lowdevco.fynzo.ui.EmptyPanel
import com.lowdevco.fynzo.withDockSpace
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
import com.lowdevco.fynzo.data.AccountType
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
    val loans = db.accounts().observeWithBalance().map { list -> list.map { it.account }.filter { it.type == AccountType.LOAN } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    /** What each loan account still owes, to prefill a new EMI's total. */
    val loanOwed = db.accounts().observeWithBalance()
        .map { list -> list.filter { it.account.type == AccountType.LOAN }.associate { it.account.id to (-it.balance).coerceAtLeast(0) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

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
    val loans by vm.loans.collectAsStateWithLifecycle()
    val loanOwed by vm.loanOwed.collectAsStateWithLifecycle()
    var viewing by remember { mutableStateOf<Subscription?>(null) }
    var editing by remember { mutableStateOf<Subscription?>(null) }
    var deletingSub by remember { mutableStateOf<Subscription?>(null) }
    var paying by remember { mutableStateOf<Subscription?>(null) }
    val today = LocalDate.now().toEpochDay()
    val active = subs.filter { (it.remaining ?: 1) > 0 }

    // Android 13+ needs permission for the "due tomorrow" reminders; ask once there's something to remind about.
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(subs.isNotEmpty()) {
        if (subs.isNotEmpty() && Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    Scaffold(
        topBar = { PageHeader("Recurring", onBack, action = "Add", onAction = {
            editing = Subscription(
                                name = "", amount = 0, cycle = Cycle.MONTHLY,
                                nextDueDate = today, accountId = accounts.firstOrNull()?.id,
                            )
        }) },
    ) { padding ->
        LazyColumn(contentPadding = padding.withDockSpace()) {
            if (subs.isEmpty()) {
                item {
                    EmptyPanel("No recurring entries", "Tap Add to schedule a bill, income or EMI and choose reminders or automatic recording.", com.lowdevco.fynzo.R.drawable.ic_recurring)
                }
            } else {
                item {
                    val bills = active.filter { it.type == TxnType.EXPENSE }.sumOf { monthlyCost(it.dueAmount(), it.cycle) }
                    val income = active.filter { it.type == TxnType.INCOME }.sumOf { monthlyCost(it.dueAmount(), it.cycle) }
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        com.lowdevco.fynzo.ui.Panel {
                            Row(Modifier.fillMaxWidth()) {
                                Text("Monthly bills & EMIs", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(formatAmount(bills, appCurrency), style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"))
                            }
                            if (income > 0) {
                                Row(Modifier.fillMaxWidth()) {
                                    Text("Monthly recurring income", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(formatAmount(income, appCurrency), style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            }
            items(subs, key = { it.id }) { s ->
                val done = s.remaining == 0
                val overdue = !done && s.nextDueDate < today
                val details = buildList {
                    add("${s.kind.label} · ${formatAmount(s.dueAmount(), appCurrency)} ${s.cycle.label.lowercase()}")
                    emiProgress(s)?.let { p ->
                        add(
                            listOfNotNull(
                                if (p.paid != null) "Paid ${p.paid} of ${p.total}" else "${p.left} left",
                                p.repaid?.let { "${formatAmount(it, appCurrency)} repaid" },
                                "${formatAmount(p.outstanding, appCurrency)} left".takeIf { !done },
                            ).joinToString(" · ")
                        )
                    }
                    loans.find { it.id == s.loanAccountId }?.let { add("Pays off ${it.name}") }
                    add(if (done) "Paid off" else "${LocalDate.ofEpochDay(s.nextDueDate).format(DayFormat)} (${dueLabel(s.nextDueDate, today)})")
                    if (s.autoAdd && !done) add("Added automatically")
                }
                RecordRow(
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
                    modifier = Modifier.clickable { viewing = s },
                )
            }
        }
    }

    viewing?.let { s ->
        val done = s.remaining == 0
        val cur = appCurrency
        val accName = accounts.find { it.id == s.accountId }?.name ?: "No account"
        val emi = emiProgress(s)
        com.lowdevco.fynzo.ui.FynzoDetailSheet(
            title = s.name,
            heroValue = formatAmount(s.dueAmount(), cur),
            heroSubtitle = if (done) "Paid off" else "${s.cycle.label} · Next ${LocalDate.ofEpochDay(s.nextDueDate).format(DayFormat)}",
            heroColor = if (s.type == TxnType.INCOME) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            badge = s.kind.label,
            badgeColor = if (s.type == TxnType.INCOME) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            details = buildList {
                add("Type" to s.kind.label)
                add("Frequency" to s.cycle.label)
                add("Next date" to if (done) "Completed" else "${LocalDate.ofEpochDay(s.nextDueDate).format(DayFormat)} (${dueLabel(s.nextDueDate, today)})")
                add((if (s.type == TxnType.INCOME) "Received in" else "Paid from") to accName)
                loans.find { it.id == s.loanAccountId }?.let { add("Pays off loan" to it.name) }
                add("Auto-add" to if (s.autoAdd) "Enabled" else "Manual")
                if (emi != null) {
                    emi.paid?.let { add("EMIs paid" to "$it of ${emi.total}") }
                    emi.repaid?.let { add("Repaid so far" to formatAmount(it, cur)) }
                    if (!done) add("Remaining" to formatAmount(emi.outstanding, cur))
                }
            },
            onDismiss = { viewing = null },
            onEdit = { viewing = null; editing = s },
            onDelete = { viewing = null; deletingSub = s },
            extraActionLabel = if (!done) (if (s.type == TxnType.INCOME) "Mark received" else "Mark paid") else null,
            onExtraAction = if (!done) ({ viewing = null; paying = s }) else null,
        )
    }

    deletingSub?.let { s ->
        com.lowdevco.fynzo.ui.FynzoDeleteDialog(
            title = "Delete ${s.name}?",
            message = "Past payments stay in your transactions.",
            onDismiss = { deletingSub = null },
            onConfirm = { vm.delete(s.id); deletingSub = null },
        )
    }

    editing?.let { s ->
        SubscriptionDialog(
            subscription = s,
            isNew = subs.none { it.id == s.id },
            accounts = accounts,
            loans = loans,
            loanOwed = loanOwed,
            onDismiss = { editing = null },
            onSave = { vm.save(it); editing = null },
            onDelete = { vm.delete(s.id); editing = null },
        )
    }

    paying?.let { s ->
        val account = accounts.find { it.id == s.accountId }
        val loan = loans.find { it.id == s.loanAccountId }?.takeIf { s.type == TxnType.EXPENSE }
        val income = s.type == TxnType.INCOME
        val next = LocalDate.ofEpochDay(nextDue(s.nextDueDate, s.cycle, s.scheduleDay())).format(DayFormat)
        val after = if (s.remaining == 1) "This is the last EMI." else "The next date moves to $next."
        AlertDialog(
            onDismissRequest = { paying = null },
            title = { Text(if (income) "Mark ${s.name} as received?" else "Mark ${s.name} as paid?") },
            text = {
                Text(
                    if (account != null && loan != null) {
                        "Moves ${formatAmount(s.dueAmount(), appCurrency)} from ${account.name} to ${loan.name} today, lowering what you owe. $after"
                    } else if (account != null) {
                        "Adds ${formatAmount(s.dueAmount(), appCurrency)} ${if (income) "income to" else "expense from"} ${account.name} today. $after"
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
    loans: List<Account>,
    loanOwed: Map<String, Long>,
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
    var loanId by remember { mutableStateOf(subscription.loanAccountId) }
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
    val extra = when {
        !emi -> 0L
        newEmi && tenure != null && amount != null -> amount % tenure
        !newEmi && installment == subscription.amount && tenure == subscription.totalPayments -> subscription.finalExtra
        else -> 0L
    }
    val valid = (!emi || (tenure != null && installment != null && installment <= (Long.MAX_VALUE - extra) / tenure)) &&
        name.isNotBlank() && installment != null && installment > 0 && (!emi || left != null)
    val today = java.time.LocalDate.now().toEpochDay()

    com.lowdevco.fynzo.ui.FynzoFormDialog(
        title = if (isNew) "New recurring entry" else "Edit ${subscription.name}",
        confirmLabel = "Save",
        confirmEnabled = valid,
        onDismiss = onDismiss,
        onConfirm = {
            onSave(
                subscription.copy(
                    name = name.trim(),
                    amount = installment!!,
                    cycle = if (emi) Cycle.MONTHLY else cycle,
                    nextDueDate = due,
                    anchorDay = if (due == subscription.nextDueDate && cycle == subscription.cycle) subscription.scheduleDay() else LocalDate.ofEpochDay(due).dayOfMonth,
                    finalExtra = extra,
                    accountId = accountId,
                    type = if (kind == Kind.INCOME) TxnType.INCOME else TxnType.EXPENSE,
                    remaining = if (emi) left else null,
                    totalPayments = if (emi) tenure else null,
                    loanAccountId = if (emi) loanId else null,
                    autoAdd = autoAdd && accountId != null,
                )
            )
        },
        onDelete = if (!isNew) ({ confirmDelete = true }) else null,
    ) {
        if (isNew) {
            Segments(Kind.entries.map { it.label }, kind.ordinal) { kind = Kind.entries[it] }
        }
        OutlinedTextField(name, { name = it }, label = { Text(if (emi) "Loan name, e.g. Phone EMI" else "Name") }, singleLine = true,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            amountText, { amountText = it },
            label = { Text(if (newEmi) "Total amount to repay" else if (emi) "Monthly EMI" else "Amount") },
            isError = amountText.isNotBlank() && amount == null,
            supportingText = if (amountText.isNotBlank() && amount == null) ({ Text("Enter an amount above 0, max 2 decimals") }) else null,
            singleLine = true,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
        if (emi) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    tenureText, { tenureText = it.filter(Char::isDigit).take(3) },
                    label = { Text("Total EMIs") },
                    isError = tenureText.isNotBlank() && tenure == null,
                    singleLine = true,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    paidText, { paidText = it.filter(Char::isDigit).take(3) },
                    label = { Text("EMIs paid") },
                    isError = paidText.isNotBlank() && tenure != null && paid == null,
                    singleLine = true,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
            }
            if (installment != null && tenure != null && paid != null && left != null) {
                Text(
                    "${formatAmount(installment, cur)} per month · $paid of $tenure paid · " +
                        "${formatAmount(installment * paid + (if (left == 0) extra else 0L), cur)} repaid · ${formatAmount(installment * left + (if (left > 0) extra else 0L), cur)} left",
                    style = MaterialTheme.typography.bodySmall,
                )
            } else if (tenure != null && paidText.isNotBlank() && paid == null) {
                Text("EMIs paid must be less than the tenure.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        } else {
            Segments(Cycle.entries.map { it.label }, cycle.ordinal) { cycle = Cycle.entries[it] }
        }
        DateField(if (emi) "Next EMI date" else "Next date", due, { if (it != null) due = it })
        if (emi && due < today) {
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
        if (emi && loans.isNotEmpty()) {
            DropdownField(
                label = "Loan account",
                options = listOf<Account?>(null) + loans,
                selected = loans.find { it.id == loanId },
                optionLabel = { it?.name ?: "None (count EMIs as spending)" },
                onSelect = { loan ->
                    loanId = loan?.id
                    // A new EMI's total is what the loan still owes.
                    val owed = loan?.let { loanOwed[it.id] }
                    if (isNew && owed != null && owed > 0) amountText = amountInputText(owed, cur)
                },
            )
            if (loanId != null) {
                Text(
                    if (accountId == null) "Choose Paid from too, so each EMI moves money into the loan."
                    else "Each EMI moves money from Paid from into this loan and lowers what you owe. It isn't counted as spending.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (accountId == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Add automatically on the date", Modifier.weight(1f))
            Switch(checked = autoAdd && accountId != null, onCheckedChange = { autoAdd = it }, enabled = accountId != null)
        }
    }

    if (confirmDelete) {
        com.lowdevco.fynzo.ui.FynzoDeleteDialog(
            title = "Delete ${subscription.name}?",
            message = "Past payments stay in your transactions.",
            onDismiss = { confirmDelete = false },
            onConfirm = onDelete,
        )
    }
}

package com.lowdevco.fynzo.ui.accounts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import com.lowdevco.fynzo.ui.RecordRow
import androidx.compose.material3.MaterialTheme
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
import com.lowdevco.fynzo.data.AccountWithBalance
import com.lowdevco.fynzo.data.FynzoDatabase
import com.lowdevco.fynzo.data.cardStatus
import com.lowdevco.fynzo.data.isEveryday
import com.lowdevco.fynzo.ui.AccountBadge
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
import com.lowdevco.fynzo.data.parseRate
import com.lowdevco.fynzo.data.LoanStatus
import com.lowdevco.fynzo.data.loanRepayment
import com.lowdevco.fynzo.ui.Segments
import com.lowdevco.fynzo.data.loanStatus
import com.lowdevco.fynzo.data.dueAmount
import com.lowdevco.fynzo.db
import com.lowdevco.fynzo.ui.appCurrency
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AccountsViewModel(private val db: FynzoDatabase) : ViewModel() {
    private val dao = db.accounts()
    /** All accounts, jars and FDs included: cards need FD balances for FD-backed limits. */
    val all = dao.observeWithBalance()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    // Enough history to cover any card's current statement cycle; cardStatus caps at today.
    val recent = db.txns().observe(LocalDate.now().toEpochDay() - 62, Long.MAX_VALUE, null, null)
        .map { rows -> rows.map { it.txn } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    /** For loans: the EMI that pays into each one. */
    val recurring = db.subscriptions().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun save(account: Account) = viewModelScope.launch { dao.upsert(account.copy(updatedAt = now())) }
    fun delete(id: String) = viewModelScope.launch { dao.delete(id) }

    companion object {
        val Factory = viewModelFactory { initializer { AccountsViewModel(db) } }
    }
}

/** Shown as picked while an account has no colour of its own: the first swatch, the app's green. */
private val DefaultAccountColor = 0xFF238636.toInt()

val AccountType.label: String
    get() = when (this) {
        AccountType.CHECKING -> "Checking"
        AccountType.SAVINGS -> "Savings"
        AccountType.CREDIT -> "Credit card"
        AccountType.CASH -> "Cash"
        AccountType.FD -> "Fixed deposit"
        AccountType.GOAL -> "Savings jar"
        AccountType.LOAN -> "Loan"
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsScreen(onBack: () -> Unit, vm: AccountsViewModel = viewModel(factory = AccountsViewModel.Factory)) {
    val all by vm.all.collectAsStateWithLifecycle()
    // Savings jars and FDs have their own screens under More.
    val allState = all
    val accounts = allState?.filter { it.account.type.isEveryday }
    val fds = allState.orEmpty().filter { it.account.type == AccountType.FD }
    val loans = allState.orEmpty().filter { it.account.type == AccountType.LOAN }
    val recurring by vm.recurring.collectAsStateWithLifecycle()
    val askNotifications = rememberAskNotifications()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val today = LocalDate.now().toEpochDay()
    var viewing by remember { mutableStateOf<AccountWithBalance?>(null) }
    var editing by remember { mutableStateOf<Account?>(null) }
    var deletingAccount by remember { mutableStateOf<Account?>(null) }
    val currency = appCurrency
    val add = { editing = Account(name = "", type = AccountType.CASH, openingBalance = 0, currency = currency) }

    Scaffold(
        topBar = { PageHeader("Accounts", onBack, action = "Add", onAction = add) },
    ) { padding ->
        LazyColumn(contentPadding = padding.withDockSpace()) {
            item {
                Summary("Total balance", accounts.orEmpty().sumOf { it.balance }, appCurrency)
            }
            when {
                accounts == null -> item { com.lowdevco.fynzo.ui.LoadingPanel() }
                accounts.isEmpty() && loans.isEmpty() -> item { EmptyPanel("Your first account", "Start with your cash, bank, credit card or loan.", com.lowdevco.fynzo.R.drawable.ic_wallet, "Add your first account", add) }
                else -> {
                val everydayOnly = accounts.filter { it.account.type != AccountType.CREDIT }
                val creditOnly = accounts.filter { it.account.type == AccountType.CREDIT }
                listOf("Bank & cash" to everydayOnly, "Credit cards" to creditOnly, "Loans" to loans)
                    .filter { it.second.isNotEmpty() }
                    .forEach { (section, list) ->
                        item(key = "sec-$section") {
                            Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                                com.lowdevco.fynzo.ui.InsetGroup(section) {
                                    list.forEachIndexed { idx, row ->
                                        if (idx > 0) com.lowdevco.fynzo.ui.InsetDivider()
                                        val (account, balance) = row
                                        Row(
                                            Modifier.fillMaxWidth().clickable { viewing = row }.padding(horizontal = 16.dp, vertical = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            AccountBadge(account, 40.dp)
                                            Column(Modifier.weight(1f)) {
                                                Text(account.name, style = MaterialTheme.typography.titleSmall)
                                                if (account.type == AccountType.LOAN) {
                                                    Text(
                                                        loanSummary(loanStatus(row, recurring), account.currency, today),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                } else if (account.type != AccountType.CREDIT) {
                                                    Text(account.type.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                } else {
                                                    val card = cardStatus(row, recent, today, fds.find { it.account.id == account.securedByFdId }?.balance)
                                                    val due = card.dueDate?.let { d ->
                                                        if (card.overdue > 0) "${formatAmount(card.overdue, account.currency)} is ${dueLabel(d, today)}"
                                                        else if (card.owed > 0) "Pay ${formatAmount(card.owed, account.currency)} by ${LocalDate.ofEpochDay(d).format(DayFormat)} (${dueLabel(d, today)})"
                                                        else "Nothing to pay"
                                                    }
                                                    Text(
                                                        listOfNotNull(
                                                            "${formatAmount(card.cycleSpend, account.currency)} spent this cycle",
                                                            card.limit?.let { limit ->
                                                                val avail = card.available!!
                                                                (if (avail < 0) "Over limit by ${formatAmount(-avail, account.currency)}" else "${formatAmount(avail, account.currency)} available") +
                                                                    (card.usedPercent?.let { " ($it% used)" } ?: "")
                                                            },
                                                            due ?: "Add due day for reminders",
                                                        ).joinToString(" · "),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = if ((card.available ?: 0) < 0 || card.overdue > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                            Text(
                                                formatAmount(balance, account.currency),
                                                style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                                                color = if (balance < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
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

    viewing?.let { row ->
        val acc = row.account
        val card = if (acc.type == AccountType.CREDIT) cardStatus(row, recent, today, fds.find { it.account.id == acc.securedByFdId }?.balance) else null
        val loan = if (acc.type == AccountType.LOAN) loanStatus(row, recurring) else null
        com.lowdevco.fynzo.ui.FynzoDetailSheet(
            title = acc.name,
            heroValue = formatAmount(loan?.owed ?: row.balance, acc.currency),
            heroSubtitle = if (loan != null) (if (loan.owed == 0L) "Paid off" else "Still to repay") else acc.type.label,
            heroColor = if (row.balance < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            badge = acc.type.label,
            icon = { AccountBadge(acc, 56.dp) },
            badgeColor = if (acc.type == AccountType.CREDIT) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            details = buildList {
                add("Account name" to acc.name)
                add("Type" to acc.type.label)
                if (card != null) {
                    add("Spent this cycle" to formatAmount(card.cycleSpend, acc.currency))
                    card.limit?.let { add("Credit limit" to formatAmount(it, acc.currency)) }
                    card.available?.let { add("Available limit" to formatAmount(it, acc.currency)) }
                    card.dueDate?.let { add((if (card.overdue > 0) "Overdue since" else "Next due date") to LocalDate.ofEpochDay(it).format(DayFormat)) }
                }
                if (loan != null) {
                    add("Still to repay" to formatAmount(loan.owed, acc.currency))
                    acc.loanTotal?.let { total ->
                        add("Total repayment" to formatAmount(total, acc.currency))
                        add("Amount repaid" to formatAmount((total - loan.owed).coerceAtLeast(0), acc.currency))
                    }
                    loan.original?.let { add("Amount borrowed" to formatAmount(it, acc.currency)) }
                    loan.repaidPercent?.let { add("Repaid" to "$it%") }
                    acc.interestRate?.let { add("Interest rate" to "${amountInputText(it.toLong(), "INR")}% a year") }
                    val emi = loan.emi
                    if (loan.owed == 0L) {
                        add("EMI" to "Paid off")
                    } else if (emi == null) {
                        add("EMI" to "Not linked. Link one under Recurring.")
                    } else {
                        add("EMI" to "${formatAmount(emi.dueAmount(), acc.currency)} · ${emi.name}")
                        add("Next EMI" to "${LocalDate.ofEpochDay(emi.nextDueDate).format(DayFormat)} (${dueLabel(emi.nextDueDate, today)})")
                        loan.paymentsLeft?.let { add("EMIs left" to "$it") }
                        loan.lastPayment?.let { add("Last EMI" to LocalDate.ofEpochDay(it).format(DayFormat)) }
                    }
                }
            },
            onDismiss = { viewing = null },
            onEdit = { viewing = null; editing = acc },
            onDelete = { viewing = null; deletingAccount = acc },
        )
    }

    deletingAccount?.let { acc ->
        com.lowdevco.fynzo.ui.FynzoDeleteDialog(
            title = "Delete ${acc.name}?",
            message = if (acc.type == AccountType.LOAN) "All payments into this loan are deleted too, so the accounts that paid it get that money back. Its EMI is unlinked and stops adding automatically."
                else "All its transactions are deleted, including transfers, so the other side of each transfer changes too. Its balance leaves Net worth, and recurring entries paid from it stop adding automatically.",
            onDismiss = { deletingAccount = null },
            onConfirm = { vm.delete(acc.id); deletingAccount = null },
        )
    }

    editing?.let { account ->
        AccountDialog(
            account = account,
            linked = recurring.any { it.loanAccountId == account.id },
            isNew = allState.orEmpty().none { it.account.id == account.id },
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
    linked: Boolean,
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
    var color by remember { mutableStateOf(account.color) }
    // Credit cards and loans: user types what they owe as a positive number; stored negative.
    fun owes(t: AccountType) = t == AccountType.CREDIT || t == AccountType.LOAN
    val sign = if (owes(type)) -1 else 1
    var opening by remember {
        mutableStateOf(if (isNew) "" else amountInputText(account.openingBalance * (if (owes(account.type)) -1 else 1), account.currency))
    }
    var originalText by remember { mutableStateOf(account.targetAmount?.let { amountInputText(it, account.currency) } ?: "") }
    var rateText by remember { mutableStateOf(account.interestRate?.let { amountInputText(it.toLong(), "INR") } ?: "") }
    var statementDay by remember { mutableStateOf(account.statementDay?.toString() ?: "") }
    var dueDay by remember { mutableStateOf(account.dueDay?.toString() ?: "") }
    var confirmDelete by remember { mutableStateOf(false) }
    val parsed = if (opening.isBlank()) 0L else parseAmount(opening, account.currency)
    fun day(text: String) = text.toIntOrNull()?.takeIf { it in 1..31 }
    val limit = if (limitText.isBlank()) null else parseAmount(limitText, account.currency)?.takeIf { it > 0 }
    val percent = percentText.toIntOrNull()?.takeIf { it in 1..100 }
    val fd = fds.find { it.id == fdId }
    val loanType = type == AccountType.LOAN
    val original = if (originalText.isBlank()) null else parseAmount(originalText, account.currency)?.takeIf { it > 0 }
    val rate = if (rateText.isBlank()) null else parseRate(rateText)
    var calculate by remember { mutableStateOf(account.loanMonths != null) }
    var monthsText by remember { mutableStateOf(account.loanMonths?.toString().orEmpty()) }
    val initialTotalText = remember {
        val initial = account.loanTotal ?: -account.openingBalance
        if (account.type == AccountType.LOAN) amountInputText(initial, account.currency) else ""
    }
    var totalText by remember { mutableStateOf(initialTotalText) }
    val months = monthsText.toIntOrNull()?.takeIf { it in 1..600 }
    val total = if (calculate) {
        if (original != null && rate != null && months != null) loanRepayment(original, rate, months) else null
    } else parseAmount(totalText, account.currency)?.takeIf { it > 0 }
    val wasLoan = account.type == AccountType.LOAN
    // Untouched total: keep the balance, so paid-off legacy loans (no total) can still be renamed.
    val keepBalance = linked || (wasLoan && (total == account.loanTotal || (!calculate && totalText == initialTotalText)))
    val loanOk = !loanType || keepBalance || (total != null && (!calculate || (months != null && total >= months)))
    // Repaid before tracking started (total - what was owed at the start); a new total must keep it.
    val repaidBefore = if (wasLoan && account.loanTotal != null) account.loanTotal + account.openingBalance else 0L
    val daysOk = type != AccountType.CREDIT ||
        ((statementDay.isBlank() || day(statementDay) != null) && (dueDay.isBlank() || day(dueDay) != null) &&
            (if (fd != null) percent != null else limitText.isBlank() || limit != null))

    com.lowdevco.fynzo.ui.FynzoFormDialog(
        title = if (isNew) "New account" else "Edit account",
        confirmLabel = "Save",
        confirmEnabled = name.isNotBlank() && (loanType || parsed != null) && daysOk && loanOk,
        onDismiss = onDismiss,
        onConfirm = {
            val credit = type == AccountType.CREDIT
            onSave(
                account.copy(
                    name = name.trim(), type = type, color = color, openingBalance = when {
                        !loanType -> parsed!! * sign
                        keepBalance -> account.openingBalance
                        else -> -total!! + repaidBefore
                    },
                    statementDay = if (credit) day(statementDay) else null,
                    dueDay = if (credit) day(dueDay) else null,
                    creditLimit = if (credit && fd == null) limit else null,
                    securedByFdId = if (credit) fd?.id else null,
                    fdLimitPercent = if (credit && fd != null) percent else null,
                    targetAmount = if (loanType && calculate) original else account.targetAmount.takeIf { loanType && account.type == AccountType.LOAN && account.loanMonths == null },
                    interestRate = if (loanType && calculate) rate else account.interestRate.takeIf { loanType && account.type == AccountType.LOAN && account.loanMonths == null },
                    loanTotal = if (linked || (keepBalance && total == null)) account.loanTotal else total.takeIf { loanType },
                    loanMonths = if (linked) account.loanMonths else months.takeIf { loanType && calculate },
                )
            )
        },
        onDelete = if (!isNew) ({ confirmDelete = true }) else null,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AccountBadge(account.copy(type = type, color = color), 56.dp)
            OutlinedTextField(
                name,
                { name = it },
                label = { Text("Name") },
                singleLine = true,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f),
            )
        }
        com.lowdevco.fynzo.ui.categories.ColorPicker(color ?: DefaultAccountColor) { color = it }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AccountType.entries.filter { it.isEveryday || it == AccountType.LOAN }.forEach {
                // Switching between owing (card, loan) and owning, or into/out of a loan, would flip the balance sign.
                FilterChip(enabled = !linked && (isNew || (owes(it) == owes(account.type) && (it == AccountType.LOAN) == wasLoan)), selected = type == it, onClick = { type = it }, label = { Text(it.label) })
            }
        }
        if (!loanType) OutlinedTextField(
            opening, { opening = it },
            label = { Text(when (type) { AccountType.CREDIT -> if (isNew) "Amount owed now" else "Opening amount owed"; else -> "Opening balance" }) },
            isError = parsed == null,
            supportingText = if (parsed == null) ({ Text("Enter a number, max 2 decimals") }) else null,
            singleLine = true,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
        if (linked) {
            account.loanTotal?.let { Text("Total repayment: ${formatAmount(it, account.currency)}") }
            Text("Edit EMIs paid in Recurring. Unlink the EMI before changing the loan terms.",
                style = MaterialTheme.typography.bodySmall)
        } else if (loanType) {
            Segments(listOf("Enter total", "Calculate"), if (calculate) 1 else 0) { calculate = it == 1 }
            if (calculate) {
                OutlinedTextField(originalText, { originalText = it }, label = { Text("Loan amount") },
                    isError = originalText.isNotBlank() && original == null, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(rateText, { rateText = it }, label = { Text("Annual interest (%)") },
                    isError = rateText.isNotBlank() && rate == null, singleLine = true,
                    supportingText = { Text("0–50% per year, monthly reducing balance") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(monthsText, { monthsText = it.filter(Char::isDigit).take(3) },
                    label = { Text("Term in months (1–600)") }, singleLine = true,
                    isError = monthsText.isNotBlank() && months == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                if (total != null && months != null && original != null) {
                    Text("Total repayment: ${formatAmount(total, account.currency)}")
                    Text("Interest: ${formatAmount(total - original, account.currency)} · EMI ≈ ${formatAmount(total / months, account.currency)}")
                }
            } else {
                OutlinedTextField(totalText, { totalText = it }, label = { Text("Total repayment including interest") },
                    isError = totalText.isNotBlank() && total == null, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
            }
            Text("Use the full term, including payments already made. Link this loan in Recurring to enter EMIs paid.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (type == AccountType.CREDIT) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    statementDay, { statementDay = it.filter(Char::isDigit).take(2) },
                    label = { Text("Statement day") },
                    isError = statementDay.isNotBlank() && day(statementDay) == null,
                    singleLine = true,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    dueDay, { dueDay = it.filter(Char::isDigit).take(2) },
                    label = { Text("Due day") },
                    isError = dueDay.isNotBlank() && day(dueDay) == null,
                    singleLine = true,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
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
                optionIcon = { AccountBadge(it) },
            )
            if (fd == null) {
                OutlinedTextField(
                    limitText, { limitText = it },
                    label = { Text("Total credit limit") },
                    isError = limitText.isNotBlank() && limit == null,
                    singleLine = true,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                OutlinedTextField(
                    percentText, { percentText = it.filter(Char::isDigit).take(3) },
                    label = { Text("Limit as % of the FD") },
                    isError = percent == null,
                    supportingText = { Text("Banks usually give 80-90% of the FD amount") },
                    singleLine = true,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Text(
                "Days are day of the month (1-31). Pay the card with a Transfer from your bank so it isn't counted as spending twice.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (confirmDelete) {
        com.lowdevco.fynzo.ui.FynzoDeleteDialog(
            title = "Delete ${account.name}?",
            message = if (account.type == AccountType.LOAN) "All payments into this loan are deleted too, so the accounts that paid it get that money back. Its EMI is unlinked and stops adding automatically."
                else "All its transactions are deleted, including transfers, so the other side of each transfer changes too. Its balance leaves Net worth, and recurring entries paid from it stop adding automatically.",
            onDismiss = { confirmDelete = false },
            onConfirm = onDelete,
        )
    }
}

/** One line under a loan: owed, progress and the next EMI. */
private fun loanSummary(loan: LoanStatus, currency: String, today: Long): String =
    if (loan.owed == 0L) "Paid off"
    else listOfNotNull(
        loan.repaidPercent?.let { "$it% repaid" },
        loan.emi?.let { "EMI ${formatAmount(it.dueAmount(), currency)} on ${LocalDate.ofEpochDay(it.nextDueDate).format(DayFormat)} (${dueLabel(it.nextDueDate, today)})" }
            ?: "No EMI linked",
        loan.paymentsLeft?.let { "$it left" },
    ).joinToString(" · ")

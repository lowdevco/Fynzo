package com.lowdevco.fynzo.ui.transactions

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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lowdevco.fynzo.data.Account
import com.lowdevco.fynzo.data.Category
import com.lowdevco.fynzo.data.CategoryType
import com.lowdevco.fynzo.data.FynzoDatabase
import com.lowdevco.fynzo.data.Txn
import com.lowdevco.fynzo.data.TxnRow
import com.lowdevco.fynzo.data.TxnType
import com.lowdevco.fynzo.data.amountInputText
import com.lowdevco.fynzo.data.formatAmount
import com.lowdevco.fynzo.data.newId
import com.lowdevco.fynzo.data.now
import com.lowdevco.fynzo.data.parseAmount
import com.lowdevco.fynzo.db
import com.lowdevco.fynzo.data.isEveryday
import com.lowdevco.fynzo.data.AccountType
import com.lowdevco.fynzo.ui.DateField
import com.lowdevco.fynzo.ui.DayFormat
import com.lowdevco.fynzo.ui.DropdownField
import com.lowdevco.fynzo.ui.MonthSwitcher
import com.lowdevco.fynzo.ui.appCurrency
import com.lowdevco.fynzo.ui.categories.ColorDot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class TransactionsViewModel(private val db: FynzoDatabase) : ViewModel() {
    val month = MutableStateFlow(YearMonth.now())
    val accountFilter = MutableStateFlow<String?>(null)
    val categoryFilter = MutableStateFlow<String?>(null)

    val rows = combine(month, accountFilter, categoryFilter, ::Triple)
        .flatMapLatest { (m, a, c) -> db.txns().observe(m.atDay(1).toEpochDay(), m.atEndOfMonth().toEpochDay(), a, c) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val accounts = db.accounts().observeWithBalance().map { list -> list.map { it.account } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val categories = db.categories().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    // The newest expense and income pre-fill the add form with the account and category used last.
    val lastExpense = db.txns().observeLatest(TxnType.EXPENSE).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val lastIncome = db.txns().observeLatest(TxnType.INCOME).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun save(txn: Txn) = viewModelScope.launch { db.txns().upsert(txn.copy(updatedAt = now())) }
    fun delete(id: String) = viewModelScope.launch { db.txns().softDelete(id) }

    companion object {
        val Factory = viewModelFactory { initializer { TransactionsViewModel(db) } }
    }
}

/** Jars and FDs are marked so transfers to them are clear. */
private fun Account.displayName() = when (type) {
    AccountType.GOAL -> "$name (savings jar)"
    AccountType.FD -> "$name (FD)"
    else -> name
}

private fun Category.displayName() = if (type == CategoryType.INCOME) "$name (income)" else name

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionsScreen(addRequest: Int = 0, vm: TransactionsViewModel = viewModel(factory = TransactionsViewModel.Factory)) {
    val rows by vm.rows.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val month by vm.month.collectAsStateWithLifecycle()
    val accountFilter by vm.accountFilter.collectAsStateWithLifecycle()
    val categoryFilter by vm.categoryFilter.collectAsStateWithLifecycle()
    val lastExpense by vm.lastExpense.collectAsStateWithLifecycle()
    val lastIncome by vm.lastIncome.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Txn?>(null) }
    fun startNew() {
        // Account and category stay empty unless filtered; the form fills them from the last
        // transaction once that has loaded (it may not have yet when opened from the widget).
        editing = Txn(
            accountId = accountFilter.orEmpty(),
            amount = 0,
            type = TxnType.EXPENSE,
            date = LocalDate.now().toEpochDay(),
        )
    }
    // Each quick-add request (Home button, app shortcut, widget) opens the add form once.
    var handledRequest by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(addRequest) {
        if (addRequest > handledRequest) {
            handledRequest = addRequest
            startNew()
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Transactions") }) },
        floatingActionButton = {
            FloatingActionButton(onClick = ::startNew) { Icon(Icons.Filled.Add, contentDescription = "Add transaction") }
        },
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            item {
                MonthSwitcher(month) { vm.month.value = it }
            }
            item {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DropdownField(
                        label = "Account",
                        options = listOf<Account?>(null) + accounts,
                        selected = accounts.find { it.id == accountFilter },
                        optionLabel = { it?.name ?: "All accounts" },
                        onSelect = { vm.accountFilter.value = it?.id },
                        modifier = Modifier.weight(1f),
                    )
                    DropdownField(
                        label = "Category",
                        options = listOf<Category?>(null) + categories,
                        selected = categories.find { it.id == categoryFilter },
                        optionLabel = { it?.displayName() ?: "All categories" },
                        onSelect = { vm.categoryFilter.value = it?.id },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            item {
                val income = rows.filter { it.txn.type == TxnType.INCOME }.sumOf { it.txn.amount }
                val expense = rows.filter { it.txn.type == TxnType.EXPENSE }.sumOf { it.txn.amount }
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Income ${formatAmount(income, appCurrency)}", color = IncomeGreen)
                    Text("Expense ${formatAmount(expense, appCurrency)}", color = MaterialTheme.colorScheme.error)
                }
            }
            if (rows.isEmpty()) {
                item { Text("No transactions this month. Tap + to add one.", Modifier.padding(16.dp)) }
            }
            rows.groupBy { it.txn.date }.forEach { (day, dayRows) ->
                item(key = "day-$day") {
                    Text(
                        LocalDate.ofEpochDay(day).format(DayFormat),
                        Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                items(dayRows, key = { it.txn.id }) { row -> TxnItem(row) { editing = row.txn } }
            }
        }
    }

    editing?.let { txn ->
        TxnDialog(
            txn = txn,
            isNew = rows.none { it.txn.id == txn.id },
            accounts = accounts,
            categories = categories,
            last = mapOf(TxnType.EXPENSE to lastExpense, TxnType.INCOME to lastIncome),
            onDismiss = { editing = null },
            onSave = { vm.save(it); editing = null },
            onDelete = { vm.delete(txn.id); editing = null },
        )
    }
}

private val IncomeGreen = Color(0xFF238636)

@Composable
private fun TxnItem(row: TxnRow, onClick: () -> Unit) {
    val t = row.txn
    val note = t.note.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
    ListItem(
        leadingContent = { ColorDot(row.categoryColor ?: 0xFF6E7681.toInt()) },
        headlineContent = {
            Text(if (t.type == TxnType.TRANSFER) "Transfer" else row.categoryName ?: "Uncategorised")
        },
        supportingContent = {
            Text(if (t.type == TxnType.TRANSFER) "${row.accountName} → ${row.toAccountName}$note" else "${row.accountName}$note")
        },
        trailingContent = {
            val amount = formatAmount(t.amount, row.currency)
            when (t.type) {
                TxnType.INCOME -> Text("+$amount", color = IncomeGreen)
                TxnType.EXPENSE -> Text("-$amount", color = MaterialTheme.colorScheme.error)
                TxnType.TRANSFER -> Text(amount)
            }
        },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TxnDialog(
    txn: Txn,
    isNew: Boolean,
    accounts: List<Account>,
    categories: List<Category>,
    last: Map<TxnType, Txn?>,
    onDismiss: () -> Unit,
    onSave: (Txn) -> Unit,
    onDelete: () -> Unit,
) {
    var type by remember { mutableStateOf(txn.type) }
    var categoryTouched by remember { mutableStateOf(false) }
    val amountFocus = remember { FocusRequester() }
    val hasAccounts = accounts.isNotEmpty()
    LaunchedEffect(hasAccounts) { if (isNew && hasAccounts) amountFocus.requestFocus() }
    val cur = appCurrency
    var amountText by remember { mutableStateOf(if (isNew) "" else amountInputText(txn.amount, accounts.find { it.id == txn.accountId }?.currency ?: cur)) }
    var accountId by remember { mutableStateOf(txn.accountId) }
    var toAccountId by remember { mutableStateOf(txn.toAccountId) }
    var categoryId by remember { mutableStateOf(txn.categoryId) }
    var date by remember { mutableStateOf(txn.date) }
    var note by remember { mutableStateOf(txn.note) }
    var confirmDelete by remember { mutableStateOf(false) }

    // Accounts may still be loading when the form opens from the widget; fall back to the first one.
    // Income and spending happen in everyday accounts; transfers can also reach savings jars and FDs.
    val everyday = accounts.filter { it.type.isEveryday }
    val fromOptions = if (type == TxnType.TRANSFER) accounts else everyday
    val account = fromOptions.find { it.id == accountId }
        ?: everyday.find { it.id == last[TxnType.EXPENSE]?.accountId }?.takeIf { isNew }
        ?: everyday.firstOrNull()?.takeIf { isNew }
    val amount = parseAmount(amountText, account?.currency ?: cur)?.takeIf { it > 0 }
    val wanted = if (type == TxnType.INCOME) CategoryType.INCOME else CategoryType.EXPENSE
    val typeCategories = categories.filter { it.type == wanted }
    // Switching between income and expense drops a category of the wrong kind; a new entry
    // starts with the category last used for that type unless the user picked one.
    val category = typeCategories.find { it.id == categoryId }
        ?: typeCategories.find { it.id == last[type]?.categoryId }.takeIf { isNew && !categoryTouched }
    val valid = amount != null && account != null &&
        (type != TxnType.TRANSFER || (toAccountId != null && toAccountId != account.id))

    fun build(): Txn {
        val transfer = type == TxnType.TRANSFER
        return txn.copy(
            type = type,
            amount = amount!!,
            accountId = account!!.id,
            toAccountId = if (transfer) toAccountId else null,
            categoryId = if (transfer) null else category?.id,
            date = date,
            note = note.trim(),
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "New transaction" else "Edit transaction") },
        text = {
            if (everyday.isEmpty()) Text("Add an account first in the Accounts tab.") else Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(type == TxnType.EXPENSE, { type = TxnType.EXPENSE }, label = { Text("Expense") })
                    FilterChip(type == TxnType.INCOME, { type = TxnType.INCOME }, label = { Text("Income") })
                    FilterChip(type == TxnType.TRANSFER, { type = TxnType.TRANSFER }, label = { Text("Transfer") })
                }
                OutlinedTextField(
                    amountText, { amountText = it },
                    label = { Text("Amount") },
                    isError = amountText.isNotBlank() && amount == null,
                    supportingText = if (amountText.isNotBlank() && amount == null) ({ Text("Enter an amount above 0, max 2 decimals") }) else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.focusRequester(amountFocus),
                )
                DropdownField(
                    label = if (type == TxnType.TRANSFER) "From account" else "Account",
                    options = fromOptions,
                    selected = account,
                    optionLabel = { it?.displayName() ?: "Choose account" },
                    onSelect = { if (it != null) accountId = it.id },
                )
                if (type == TxnType.TRANSFER) {
                    DropdownField(
                        label = "To account",
                        options = accounts.filter { it.id != account?.id },
                        selected = accounts.find { it.id == toAccountId && it.id != account?.id },
                        optionLabel = { it?.displayName() ?: "Choose account" },
                        onSelect = { if (it != null) toAccountId = it.id },
                    )
                } else {
                    DropdownField(
                        label = "Category",
                        options = listOf<Category?>(null) + typeCategories,
                        selected = category,
                        optionLabel = { it?.name ?: "Uncategorised" },
                        onSelect = { categoryId = it?.id; categoryTouched = true },
                    )
                }
                DateField("Date", date, { if (it != null) date = it })
                OutlinedTextField(note, { note = it }, label = { Text("Note (optional)") }, singleLine = true)
                if (!isNew) {
                    Row {
                        // Same transaction again today, e.g. the daily auto fare.
                        TextButton(enabled = valid, onClick = {
                            onSave(build().copy(id = newId(), date = LocalDate.now().toEpochDay(), createdAt = now()))
                        }) { Text("Repeat today") }
                        TextButton(onClick = { confirmDelete = true }) {
                            Text("Delete", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onSave(build()) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )


    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this transaction?") },
            text = { Text("The account balance will be updated.") },
            confirmButton = {
                TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

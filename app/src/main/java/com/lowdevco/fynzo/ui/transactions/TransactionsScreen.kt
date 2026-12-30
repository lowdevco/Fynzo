package com.lowdevco.fynzo.ui.transactions

import com.lowdevco.fynzo.withDockSpace
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.VerticalDivider
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.lowdevco.fynzo.R
import com.lowdevco.fynzo.ui.InsetDivider
import com.lowdevco.fynzo.ui.InsetGroup
import com.lowdevco.fynzo.ui.Segments
import com.lowdevco.fynzo.ui.fynzoCardBorder
import com.lowdevco.fynzo.ui.fynzoHairline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.lowdevco.fynzo.ui.PageHeader
import com.lowdevco.fynzo.ui.EmptyPanel
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.lowdevco.fynzo.ui.AccountBadge
import com.lowdevco.fynzo.ui.FynzoMenu
import com.lowdevco.fynzo.ui.categories.CategoryBadge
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
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val accounts = db.accounts().observeWithBalance().map { list -> list.map { it.account } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val balances = db.accounts().observeWithBalance().map { list -> list.associate { it.account.id to it.balance } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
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
    AccountType.LOAN -> "$name (loan)"
    else -> name
}

private fun Category.displayName() = if (type == CategoryType.INCOME) "$name (income)" else name

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionsScreen(addRequest: Int = 0, onHandled: () -> Unit = {}, onAccounts: () -> Unit = {}, vm: TransactionsViewModel = viewModel(factory = TransactionsViewModel.Factory)) {
    val rows by vm.rows.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val balances by vm.balances.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val month by vm.month.collectAsStateWithLifecycle()
    val accountFilter by vm.accountFilter.collectAsStateWithLifecycle()
    val categoryFilter by vm.categoryFilter.collectAsStateWithLifecycle()
    val lastExpense by vm.lastExpense.collectAsStateWithLifecycle()
    val lastIncome by vm.lastIncome.collectAsStateWithLifecycle()
    var viewing by remember { mutableStateOf<TxnRow?>(null) }
    var editing by remember { mutableStateOf<Txn?>(null) }
    var deletingTxn by remember { mutableStateOf<Txn?>(null) }
    var search by remember { mutableStateOf("") }
    var typeFilter by remember { mutableStateOf(0) } // 0 = All, 1 = Expense, 2 = Income, 3 = Transfer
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
    LaunchedEffect(addRequest) {
        if (addRequest > 0) {
            startNew()
            onHandled()
        }
    }

    val filtered = remember(rows, search, typeFilter) {
        val list = rows ?: return@remember null
        val q = search.trim().lowercase()
        list.filter { r ->
            val typeOk = when (typeFilter) {
                1 -> r.txn.type == TxnType.EXPENSE
                2 -> r.txn.type == TxnType.INCOME
                3 -> r.txn.type == TxnType.TRANSFER
                else -> true
            }
            val queryOk = q.isEmpty() ||
                r.txn.note.lowercase().contains(q) ||
                (r.categoryName?.lowercase()?.contains(q) == true) ||
                r.accountName.lowercase().contains(q) ||
                (r.toAccountName?.lowercase()?.contains(q) == true)
            typeOk && queryOk
        }
    }

    Scaffold(
        topBar = { PageHeader("Transactions") },
    ) { padding ->
        LazyColumn(contentPadding = padding.withDockSpace(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                MonthSwitcher(month) { vm.month.value = it }
            }
            item {
                val colors = MaterialTheme.colorScheme
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Apple-style search pill
                    Surface(
                        Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = colors.surfaceContainer,
                        border = fynzoCardBorder(),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Filled.Search, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                            Box(Modifier.weight(1f)) {
                                if (search.isEmpty()) {
                                    Text("Search notes, categories, accounts...", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                                }
                                BasicTextField(
                                    value = search,
                                    onValueChange = { search = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                                    cursorBrush = SolidColor(colors.primary),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            if (search.isNotEmpty()) {
                                IconButton(onClick = { search = "" }, modifier = Modifier.size(20.dp)) {
                                    Icon(Icons.Filled.Close, "Clear search", Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    // Sliding segmented filter
                    Segments(listOf("All", "Expense", "Income", "Transfer"), typeFilter) { typeFilter = it }
                    // Compact filter pills
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterPill(
                            selected = accounts.find { it.id == accountFilter },
                            options = listOf<Account?>(null) + accounts,
                            optionLabel = { it?.name ?: "All accounts" },
                            onSelect = { vm.accountFilter.value = it?.id },
                            optionIcon = { AccountBadge(it) },
                            modifier = Modifier.weight(1f),
                        )
                        FilterPill(
                            selected = categories.find { it.id == categoryFilter },
                            options = listOf<Category?>(null) + categories,
                            optionLabel = { it?.displayName() ?: "All categories" },
                            onSelect = { vm.categoryFilter.value = it?.id },
                            optionIcon = { CategoryBadge(it) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            item {
                val list = filtered.orEmpty()
                val income = list.filter { it.txn.type == TxnType.INCOME }.sumOf { it.txn.amount }
                val expense = list.filter { it.txn.type == TxnType.EXPENSE }.sumOf { it.txn.amount }
                val net = income - expense
                val colors = MaterialTheme.colorScheme
                Surface(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(20.dp),
                    color = colors.surfaceContainer,
                    border = fynzoCardBorder(),
                ) {
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CashflowCell("In", "+${formatAmount(income, appCurrency)}", IncomeGreen, Modifier.weight(1f))
                        VerticalDivider(thickness = 0.5.dp, color = fynzoHairline())
                        CashflowCell("Out", "-${formatAmount(expense, appCurrency)}", colors.error, Modifier.weight(1f))
                        VerticalDivider(thickness = 0.5.dp, color = fynzoHairline())
                        CashflowCell("Net", (if (net >= 0) "+" else "−") + formatAmount(kotlin.math.abs(net), appCurrency), colors.onSurface, Modifier.weight(1f))
                    }
                }
            }
            when {
                filtered == null -> item { com.lowdevco.fynzo.ui.LoadingPanel() }
                filtered.isEmpty() -> item {
                    if (search.isNotBlank() || typeFilter != 0 || accountFilter != null || categoryFilter != null) {
                        EmptyPanel("No matching transactions", "Nothing this month fits your search and filters.", R.drawable.ic_activity, "Clear filters") {
                            search = ""; typeFilter = 0; vm.accountFilter.value = null; vm.categoryFilter.value = null
                        }
                    } else {
                        EmptyPanel("Nothing recorded this month", "Add what you spend and earn to see where your money goes.", R.drawable.ic_activity, "Add a transaction", ::startNew)
                    }
                }
                else -> {
                    val todayEpoch = LocalDate.now().toEpochDay()
                    filtered.groupBy { it.txn.date }.forEach { (day, dayRows) ->
                        item(key = "day-$day") {
                            val label = when (day) {
                                todayEpoch -> "Today · ${LocalDate.ofEpochDay(day).format(DayFormat)}"
                                todayEpoch - 1 -> "Yesterday · ${LocalDate.ofEpochDay(day).format(DayFormat)}"
                                else -> LocalDate.ofEpochDay(day).format(DayFormat)
                            }
                            Box(Modifier.padding(horizontal = 16.dp)) {
                                InsetGroup(label) {
                                    dayRows.forEachIndexed { idx, row ->
                                        if (idx > 0) InsetDivider()
                                        TxnItem(row) { viewing = row }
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
        val t = row.txn
        val income = t.type == TxnType.INCOME
        val transfer = t.type == TxnType.TRANSFER
        val amt = formatAmount(t.amount, row.currency)
        com.lowdevco.fynzo.ui.FynzoDetailSheet(
            title = "Transaction",
            heroValue = when (t.type) {
                TxnType.INCOME -> "+$amt"
                TxnType.EXPENSE -> "-$amt"
                TxnType.TRANSFER -> amt
            },
            heroSubtitle = LocalDate.ofEpochDay(t.date).format(DayFormat),
            heroColor = if (income) IncomeGreen else MaterialTheme.colorScheme.onSurface,
            badge = when (t.type) {
                TxnType.INCOME -> "Income"
                TxnType.EXPENSE -> "Expense"
                TxnType.TRANSFER -> "Transfer"
            },
            badgeColor = if (income) IncomeGreen else if (transfer) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            icon = {
                if (!transfer && row.categoryColor != null) CategoryBadge(row.categoryColor, row.categoryIcon, t.categoryId, 56.dp)
                else com.lowdevco.fynzo.ui.categories.IconBadge(
                    painterResource(if (transfer) R.drawable.ic_activity else if (income) R.drawable.ic_wallet else R.drawable.ic_bag), IncomeGreen, 56.dp)
            },
            details = listOf(
                "Category" to if (transfer) "Transfer" else row.categoryName ?: "Uncategorised",
                (if (transfer) "From" else "Account") to row.accountName,
                "To" to (row.toAccountName ?: ""),
                "Note" to t.note,
            ),
            onDismiss = { viewing = null },
            onEdit = { viewing = null; editing = t },
            onDelete = { viewing = null; deletingTxn = t },
            extraActionLabel = "Repeat today",
            onExtraAction = {
                vm.save(t.copy(id = newId(), date = LocalDate.now().toEpochDay(), createdAt = now()))
                viewing = null
            },
        )
    }

    deletingTxn?.let { txn ->
        com.lowdevco.fynzo.ui.FynzoDeleteDialog(
            title = "Delete this transaction?",
            message = "The account balance will be updated.",
            onDismiss = { deletingTxn = null },
            onConfirm = { vm.delete(txn.id); deletingTxn = null },
        )
    }

    editing?.let { txn ->
        TxnDialog(
            txn = txn,
            // Decided once: after Save the row appears and would flip this mid-close.
            isNew = remember(txn.id) { rows.orEmpty().none { it.txn.id == txn.id } },
            accounts = accounts,
            balances = balances,
            categories = categories,
            last = mapOf(TxnType.EXPENSE to lastExpense, TxnType.INCOME to lastIncome),
            onAccounts = { editing = null; onAccounts() },
            onDismiss = { editing = null },
            onSave = { vm.save(it); editing = null },
            onDelete = { vm.delete(txn.id); editing = null },
        )
    }
}

private val IncomeGreen: Color @Composable get() = MaterialTheme.colorScheme.primary

@Composable
private fun CashflowCell(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(2.dp))
        Text(
            value,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun <T> FilterPill(
    selected: T,
    options: List<T>,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
    optionIcon: @Composable (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val active = selected != null
    val colors = MaterialTheme.colorScheme
    Box(modifier) {
        Surface(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).clickable { expanded = true },
            shape = RoundedCornerShape(13.dp),
            color = if (active) colors.primaryContainer else colors.surfaceContainer,
            border = fynzoCardBorder(),
        ) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    optionLabel(selected),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (active) colors.primary else colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(Icons.Filled.KeyboardArrowDown, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
            }
        }
        FynzoMenu(expanded, { expanded = false }, options, selected, optionLabel, onSelect, optionIcon = optionIcon)
    }
}

@Composable
private fun TxnItem(row: TxnRow, onClick: () -> Unit) {
    val t = row.txn
    val colors = MaterialTheme.colorScheme
    val income = t.type == TxnType.INCOME
    val transfer = t.type == TxnType.TRANSFER
    val icon = if (transfer) R.drawable.ic_activity else if (income) R.drawable.ic_wallet else R.drawable.ic_bag
    val note = t.note.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!transfer && row.categoryColor != null) CategoryBadge(row.categoryColor, row.categoryIcon, t.categoryId)
        else Icon(
            painterResource(icon),
            null,
            Modifier.size(40.dp).background(colors.primaryContainer, RoundedCornerShape(12.dp)).padding(9.dp),
            tint = colors.primary,
        )
        Column(Modifier.weight(1f)) {
            Text(
                if (transfer) "Transfer" else row.categoryName ?: "Uncategorised",
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (transfer) "${row.accountName} → ${row.toAccountName}$note" else "${row.accountName}$note",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val amount = formatAmount(t.amount, row.currency)
        Text(
            when (t.type) {
                TxnType.INCOME -> "+$amount"
                TxnType.EXPENSE -> "-$amount"
                TxnType.TRANSFER -> amount
            },
            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            color = when (t.type) {
                TxnType.INCOME -> IncomeGreen
                TxnType.EXPENSE -> colors.onSurface
                TxnType.TRANSFER -> colors.onSurfaceVariant
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TxnDialog(
    txn: Txn,
    isNew: Boolean,
    accounts: List<Account>,
    balances: Map<String, Long>,
    categories: List<Category>,
    last: Map<TxnType, Txn?>,
    onAccounts: () -> Unit,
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
    // Existing jar/FD transfers stay editable even with no everyday account.
    val noAccounts = everyday.isEmpty() && (isNew || txn.type != TxnType.TRANSFER)
    val fromOptions = if (type == TxnType.TRANSFER) accounts else everyday
    val account = fromOptions.find { it.id == accountId }
        ?: everyday.find { it.id == (last[type] ?: last[TxnType.EXPENSE])?.accountId }?.takeIf { isNew }
        ?: everyday.firstOrNull()?.takeIf { isNew }
    val amount = parseAmount(amountText, account?.currency ?: cur)?.takeIf { it > 0 }
    val wanted = if (type == TxnType.INCOME) CategoryType.INCOME else CategoryType.EXPENSE
    val typeCategories = categories.filter { it.type == wanted }
    // Switching between income and expense drops a category of the wrong kind; a new entry
    // starts with the category last used for that type unless the user picked one.
    val category = typeCategories.find { it.id == categoryId }
        ?: typeCategories.find { it.id == last[type]?.categoryId }.takeIf { isNew && !categoryTouched }
    // A jar or FD can't pay out more than it holds (an edit gets its own old amount back first).
    val available = account?.takeIf { type == TxnType.TRANSFER && (it.type == AccountType.GOAL || it.type == AccountType.FD) }?.let {
        (balances[it.id] ?: 0) + if (!isNew && txn.type == TxnType.TRANSFER && txn.accountId == it.id) txn.amount else 0
    }
    val overdrawn = amount != null && available != null && amount > available
    val valid = amount != null && account != null && !overdrawn &&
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

    com.lowdevco.fynzo.ui.FynzoFormDialog(
        title = if (isNew) "New transaction" else "Edit transaction",
        confirmLabel = if (noAccounts) "Open accounts" else "Save",
        confirmEnabled = if (noAccounts) true else valid,
        onDismiss = onDismiss,
        onConfirm = { if (noAccounts) onAccounts() else onSave(build()) },
        onDelete = if (!isNew && !noAccounts) ({ confirmDelete = true }) else null,
    ) {
        if (noAccounts) {
            Text(
                "Create a cash, bank or credit account before adding a transaction.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Segments(listOf("Income", "Expense", "Transfer"), type.ordinal) { type = TxnType.entries[it] }
            OutlinedTextField(
                amountText, { amountText = it },
                label = { Text("Amount") },
                isError = (amountText.isNotBlank() && amount == null) || overdrawn,
                supportingText = when {
                    amountText.isNotBlank() && amount == null -> ({ Text("Enter an amount above 0, max 2 decimals") })
                    overdrawn -> ({ Text("${account?.name} holds only ${formatAmount(available!!, account?.currency ?: cur)}") })
                    type == TxnType.TRANSFER && account?.type == AccountType.LOAN -> ({ Text("Moving money out of a loan adds to what you owe.") })
                    else -> null
                },
                singleLine = true,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth().focusRequester(amountFocus),
            )
            DropdownField(
                label = if (type == TxnType.TRANSFER) "From account" else "Account",
                options = fromOptions,
                selected = account,
                optionLabel = { it?.displayName() ?: "Choose account" },
                onSelect = { if (it != null) accountId = it.id },
                optionIcon = { AccountBadge(it) },
            )
            if (type == TxnType.TRANSFER) {
                DropdownField(
                    label = "To account",
                    options = accounts.filter { it.id != account?.id },
                    selected = accounts.find { it.id == toAccountId && it.id != account?.id },
                    optionLabel = { it?.displayName() ?: "Choose account" },
                    onSelect = { if (it != null) toAccountId = it.id },
                    optionIcon = { AccountBadge(it) },
                )
            } else {
                DropdownField(
                    label = "Category",
                    options = listOf<Category?>(null) + typeCategories,
                    selected = category,
                    optionLabel = { it?.name ?: "Uncategorised" },
                    onSelect = { categoryId = it?.id; categoryTouched = true },
                    optionIcon = { CategoryBadge(it) },
                )
            }
            DateField("Date", date, { if (it != null) date = it })
            OutlinedTextField(
                note,
                { note = it },
                label = { Text("Note (optional)") },
                singleLine = true,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            if (!isNew) {
                TextButton(enabled = valid, onClick = {
                    onSave(build().copy(id = newId(), date = LocalDate.now().toEpochDay(), createdAt = now()))
                }) { Text("Repeat today") }
            }
        }
    }

    if (confirmDelete) {
        com.lowdevco.fynzo.ui.FynzoDeleteDialog(
            title = "Delete this transaction?",
            message = "The account balance will be updated.",
            onDismiss = { confirmDelete = false },
            onConfirm = onDelete,
        )
    }
}

package com.lowdevco.fynzo.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lowdevco.fynzo.data.Account
import com.lowdevco.fynzo.data.formatAmount
import com.lowdevco.fynzo.data.parseAmount

/**
 * Asks how much to move between [target] (a jar or FD) and one of [accounts]. [into] = money goes
 * into the target. [max] caps the amount (what the target holds, when taking money out).
 */
@Composable
fun MoveMoneyDialog(
    title: String,
    target: Account,
    into: Boolean,
    accounts: List<Account>,
    max: Long? = null,
    note: String? = null,
    onDismiss: () -> Unit,
    onMove: (amount: Long, account: Account) -> Unit,
) {
    val cur = appCurrency
    var amountText by remember { mutableStateOf("") }
    var account by remember { mutableStateOf(accounts.firstOrNull()) }
    val amount = parseAmount(amountText, cur)?.takeIf { it > 0 && (max == null || it <= max) }
    FynzoFormDialog(
        title = title,
        confirmLabel = "Move",
        confirmEnabled = amount != null && account != null,
        onDismiss = onDismiss,
        onConfirm = { onMove(amount!!, account!!) },
    ) {
        OutlinedTextField(
            amountText, { amountText = it },
            label = { Text("Amount") },
            isError = amountText.isNotBlank() && amount == null,
            supportingText = max?.let { { Text("Up to ${formatAmount(it, cur)}") } },
            singleLine = true,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = androidx.compose.ui.Modifier.fillMaxWidth(),
        )
        DropdownField(
            label = if (into) "From" else "To",
            options = accounts,
            selected = account,
            optionLabel = { it?.name ?: "Choose account" },
            onSelect = { account = it },
            optionIcon = { AccountBadge(it) },
        )
        Text(
            note ?: "Recorded as a transfer ${if (into) "into" else "out of"} ${target.name}. It doesn't count as spending or income.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

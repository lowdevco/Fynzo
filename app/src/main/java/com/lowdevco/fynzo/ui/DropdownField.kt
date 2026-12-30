package com.lowdevco.fynzo.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.lowdevco.fynzo.R
import com.lowdevco.fynzo.data.Account
import com.lowdevco.fynzo.data.AccountType
import com.lowdevco.fynzo.ui.categories.CategoryIcons
import com.lowdevco.fynzo.ui.categories.IconBadge

/** A read-only text field that opens a menu of [options]. T may be nullable, e.g. null = "All". */
@Composable
fun <T> DropdownField(
    label: String,
    options: List<T>,
    selected: T,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    optionIcon: (@Composable (T) -> Unit)? = null,
) {
    var open by remember { mutableStateOf(false) }
    var width by remember { mutableIntStateOf(0) }
    val arrow by animateFloatAsState(if (open) 180f else 0f, label = "arrow")
    Box(modifier.onSizeChanged { width = it.width }) {
        OutlinedTextField(
            value = optionLabel(selected),
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            leadingIcon = optionIcon?.let { { it(selected) } },
            trailingIcon = { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, Modifier.rotate(arrow)) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        // The read-only field swallows taps, so a transparent layer on top opens the menu.
        Box(Modifier.matchParentSize().clickable(role = Role.DropdownList, onClickLabel = label) { open = true })
        FynzoMenu(
            open, { open = false }, options, selected, optionLabel, onSelect,
            Modifier.widthIn(min = with(LocalDensity.current) { width.toDp() }), optionIcon,
        )
    }
}

/** The app's dropdown menu: rounded card, an icon per option and a tick on the current choice. */
@Composable
internal fun <T> FynzoMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    options: List<T>,
    selected: T,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    optionIcon: (@Composable (T) -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = modifier.heightIn(max = 400.dp),
        offset = DpOffset(0.dp, 6.dp),
        shape = RoundedCornerShape(20.dp),
        containerColor = colors.surfaceContainerHigh,
        shadowElevation = 10.dp,
        border = fynzoCardBorder(),
    ) {
        options.forEach { option ->
            val current = option == selected
            DropdownMenuItem(
                text = {
                    Text(
                        optionLabel(option),
                        color = if (current) colors.primary else colors.onSurface,
                        fontWeight = if (current) FontWeight.SemiBold else FontWeight.Medium,
                    )
                },
                onClick = { onSelect(option); onDismiss() },
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 1.dp).clip(RoundedCornerShape(14.dp))
                    .background(if (current) colors.primary.copy(alpha = 0.09f) else Color.Transparent)
                    .semantics { this.selected = current },
                leadingIcon = optionIcon?.let { { it(option) } },
                trailingIcon = if (current) ({ Icon(Icons.Filled.Check, null, Modifier.size(20.dp), tint = colors.primary) }) else null,
            )
        }
    }
}

/** Icon for an account; null is "All accounts" or "No account". */
@Composable
internal fun AccountBadge(account: Account?, size: Dp = 34.dp) {
    val painter = when (account?.type) {
        AccountType.CHECKING, AccountType.SAVINGS -> rememberVectorPainter(CategoryIcons.getValue("bank"))
        AccountType.CREDIT -> rememberVectorPainter(CategoryIcons.getValue("card"))
        AccountType.CASH -> rememberVectorPainter(CategoryIcons.getValue("cash"))
        AccountType.GOAL -> painterResource(R.drawable.ic_jars)
        AccountType.FD -> painterResource(R.drawable.ic_fds)
        AccountType.LOAN -> painterResource(R.drawable.ic_debts)
        null -> painterResource(R.drawable.ic_wallet)
    }
    val color = if (account == null) Color(0xFF6E7681) else account.color?.let { Color(it) } ?: MaterialTheme.colorScheme.primary
    IconBadge(painter, color, size)
}

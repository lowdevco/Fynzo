package com.lowdevco.fynzo.ui.dashboard

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lowdevco.fynzo.R
import com.lowdevco.fynzo.data.TxnRow
import com.lowdevco.fynzo.ui.categories.CategoryBadge
import com.lowdevco.fynzo.data.TxnType
import com.lowdevco.fynzo.data.formatAmount
import com.lowdevco.fynzo.ui.appCurrency
import com.lowdevco.fynzo.ui.theme.Poppins
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable
private fun Money(text: String, maxSize: Int, modifier: Modifier = Modifier, color: Color = LocalContentColor.current) {
    BasicText(text, modifier, maxLines = 1,
        style = androidx.compose.ui.text.TextStyle(fontFamily = Poppins, fontWeight = FontWeight.Bold,
            letterSpacing = (-0.4).sp, fontFeatureSettings = "tnum", color = color),
        autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = maxSize.sp, stepSize = 1.sp))
}

/** The balance eye toggle: hides every amount on the dashboard, not just the balance. */
internal val LocalHideAmounts = androidx.compose.runtime.compositionLocalOf { false }

/** formatAmount, masked while [LocalHideAmounts] is on. Usable inside non-composable lambdas. */
internal val amountText: (Long, String) -> String
    @Composable get() {
        val hide = LocalHideAmounts.current
        return { v, c -> if (hide) "••••••" else formatAmount(v, c) }
    }

@Composable
internal fun BalancePanel(balance: Long, month: MonthTotal, accounts: () -> Unit, onToggleHidden: () -> Unit) {
    val hidden = LocalHideAmounts.current
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val green = MaterialTheme.colorScheme.primary
    val currency = appCurrency
    val shownBalance = com.lowdevco.fynzo.ui.animatedAmount(balance)
    val shownIncome = com.lowdevco.fynzo.ui.animatedAmount(month.income)
    val shownExpense = com.lowdevco.fynzo.ui.animatedAmount(month.expense)
    fun display(value: Long) = if (hidden) "••••••" else formatAmount(value, currency)
    val gradient = if (dark) listOf(Color(0xFF165632), Color(0xFF01371F))
        else listOf(Color(0xFFE6F8EF), Color(0xFFD2F9E0))
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(19.dp)).background(Brush.linearGradient(gradient))
        .clickable(onClickLabel = "Open accounts", onClick = accounts)) {
        Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            repeat(18) { index ->
                val d = index * w * 0.012f
                val curve = Path().apply {
                    moveTo(w * .59f + d, -5f)
                    cubicTo(w * .66f + d, h * .42f, w * .88f, h * .38f, w + 4f, h * .18f + d)
                }
                drawPath(curve, Color.White.copy(alpha = if (dark) .14f else .68f), style = Stroke(.65.dp.toPx()))
            }
        }
        Column(Modifier.padding(horizontal = 18.dp, vertical = 15.dp)) {
            Text("Total balance", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Money(display(shownBalance), 32, Modifier.weight(1f, fill = false))
                IconButton(onClick = onToggleHidden) {
                    Icon(painterResource(R.drawable.ic_eye), if (hidden) "Show balance" else "Hide balance", Modifier.size(21.dp))
                    if (hidden) Canvas(Modifier.size(20.dp)) {
                        drawLine(green, Offset.Zero, Offset(size.width, size.height), 2.dp.toPx())
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 10.dp), color = LocalContentColor.current.copy(alpha = .12f))
            Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                for (income in listOf(true, false)) {
                    if (!income) VerticalDivider(Modifier.padding(horizontal = 10.dp), color = LocalContentColor.current.copy(alpha = .13f))
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(if (income) R.drawable.ic_up else R.drawable.ic_down), null,
                            Modifier.size(22.dp), tint = if (income) green else if (dark) Color(0xFFFF8077) else Color(0xFFDC4439))
                        Column(Modifier.padding(start = 6.dp)) {
                            Text(if (income) "Income" else "Expenses", style = MaterialTheme.typography.bodySmall)
                            Money(display(if (income) shownIncome else shownExpense), 17)
                        }
                    }
                }
            }
        }
    }
}

private val monthLabel = DateTimeFormatter.ofPattern("MMMM")
private val dateLabel = DateTimeFormatter.ofPattern("MMM d, yyyy")

@Composable
internal fun SpendingPanel(rows: List<TxnRow>, months: List<MonthTotal>, open: (String) -> Unit) {
    val money = amountText
    var selected by rememberSaveable { mutableIntStateOf(months.lastIndex) }
    var expanded by remember { mutableStateOf(false) }
    val month = months[selected].month
    val categories = remember(rows, month) { spendingByCategory(rows, month, top = 3).filter { it.total > 0 } }
    val total = categories.sumOf { it.total }
    val colors = MaterialTheme.colorScheme
    val palette = categories.map { com.lowdevco.fynzo.ui.categories.categoryTint(it.color) }
    Surface(shape = RoundedCornerShape(20.dp), color = colors.surfaceContainer,
        border = com.lowdevco.fynzo.ui.fynzoCardBorder()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Spending", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Box {
                    OutlinedButton(onClick = { expanded = true }, shape = RoundedCornerShape(11.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        border = BorderStroke(1.dp, colors.outlineVariant)) {
                        Text(month.format(monthLabel), color = colors.onSurface, style = MaterialTheme.typography.labelLarge)
                        Icon(Icons.Filled.KeyboardArrowDown, "Choose month", Modifier.size(18.dp), tint = colors.onSurface)
                    }
                    com.lowdevco.fynzo.ui.FynzoMenu(expanded, { expanded = false }, months.indices.reversed().toList(), selected,
                        { months[it].month.format(DateTimeFormatter.ofPattern("MMMM yyyy")) }, { selected = it })
                }
            }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .clickable(onClickLabel = "View spending details") { open("stats?month=$month") }
                .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Box(Modifier.weight(1f).widthIn(max = 176.dp).aspectRatio(1f), contentAlignment = Alignment.Center) {
                    val track = colors.outlineVariant
                    var entered by remember(month) { mutableStateOf(false) }
                    LaunchedEffect(month, total) { entered = total > 0 }
                    val progress by animateFloatAsState(if (entered) 1f else 0f, tween(480))
                    Canvas(Modifier.fillMaxSize()) {
                        val thickness = size.minDimension * .15f
                        val radius = (size.minDimension - thickness) / 2
                        if (total == 0L) drawCircle(track, radius, style = Stroke(thickness))
                        var angle = -90f
                        categories.forEachIndexed { i, category ->
                            val sweep = category.total.toFloat() / total * 360f * progress
                            val gap = if (categories.size == 1) 0f else minOf(2.5f, sweep * .15f)
                            drawArc(palette[i], angle + gap / 2, sweep - gap, false,
                                topLeft = Offset(thickness / 2, thickness / 2),
                                size = Size(radius * 2, radius * 2), style = Stroke(thickness))
                            angle += sweep
                        }
                    }
                    Money(money(total, appCurrency), 17, Modifier.fillMaxWidth(.64f)
                        .wrapContentWidth(Alignment.CenterHorizontally))
                }
                Column(Modifier.weight(1.1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (categories.isEmpty()) {
                        Text("No expenses yet", style = MaterialTheme.typography.titleSmall)
                        Text("Your spending by category will appear here.", style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant)
                    }
                    categories.forEachIndexed { i, item ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(11.dp).background(palette[i], CircleShape))
                            Text(item.name, Modifier.weight(1f).padding(horizontal = 7.dp), maxLines = 1,
                                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                            Text("${(item.total * 100.0 / total).roundToInt()}%", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RecentActivity(rows: List<TxnRow>, viewAll: () -> Unit) {
    val money = amountText
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Recent transactions", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold, fontSize = 18.sp)
            TextButton(onClick = viewAll) { Text("View all") }
        }
        if (rows.isEmpty()) {
            Text("Tap + to add your first transaction.", Modifier.padding(vertical = 12.dp),
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        rows.forEachIndexed { index, row ->
            val txn = row.txn
            val income = txn.type == TxnType.INCOME
            val transfer = txn.type == TxnType.TRANSFER
            val icon = if (transfer) R.drawable.ic_activity else if (income) R.drawable.ic_wallet else R.drawable.ic_bag
            if (index > 0) HorizontalDivider(color = colors.outlineVariant)
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!transfer && row.categoryColor != null) CategoryBadge(row.categoryColor, row.categoryIcon, txn.categoryId)
                else Icon(painterResource(icon), null, Modifier.size(40.dp).background(colors.primaryContainer,
                    RoundedCornerShape(12.dp)).padding(9.dp), tint = colors.primary)
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(txn.note.ifBlank { if (transfer) "Transfer" else row.categoryName ?: row.accountName },
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(LocalDate.ofEpochDay(txn.date).format(dateLabel), style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant)
                }
                val sign = if (transfer) "" else if (income) "+" else "−"
                Money(sign + money(txn.amount, row.currency), 15, Modifier.widthIn(max = 132.dp),
                    if (income) colors.primary else colors.onSurface)
            }
        }
    }
}

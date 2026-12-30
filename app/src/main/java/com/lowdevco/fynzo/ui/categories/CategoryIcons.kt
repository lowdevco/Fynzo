package com.lowdevco.fynzo.ui.categories

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lowdevco.fynzo.data.Category
import com.lowdevco.fynzo.ui.Segments
import java.text.BreakIterator

/** Built-in icons in the app's outline style. The keys are saved in the database: never rename or remove one. */
internal val CategoryIcons: Map<String, ImageVector> = mapOf(
    "food" to "M7,3 V21 M4,3 V8 A3,3 0,0 0,10 8 V3 M17,21 V3 C14.5,4.5 13.5,8 13.5,13 H17",
    "coffee" to "M5,9 H17 V15 A4,4 0,0 1,13 19 H9 A4,4 0,0 1,5 15 Z M17,10 H18 A2.5,2.5 0,0 1,18 15 H17 M9,3 V5.5 M13,3 V5.5",
    "groceries" to "M3,4 H5.5 L8,15 H18 L20,7.5 H6.3 M7.8,19 a1.2,1.2 0,1 0,2.4 0 a1.2,1.2 0,1 0,-2.4 0 M15.8,19 a1.2,1.2 0,1 0,2.4 0 a1.2,1.2 0,1 0,-2.4 0",
    "shopping" to "M5,8 H19 L20,21 H4 Z M9,11 V6 A3,3 0,0 1,15 6 V11",
    "clothes" to "M9,4 A3,3 0,0 0,15 4 L21,7 L19,11 L17,10 V20 H7 V10 L5,11 L3,7 Z",
    "gift" to "M4,11 H20 V21 H4 Z M3,7 H21 V11 H3 Z M12,7 V21 M12,7 C8,7 7,3 9.5,3 C11.5,3 12,7 12,7 C12,7 12.5,3 14.5,3 C17,3 16,7 12,7",
    "home" to "M4,11 L12,4 L20,11 V20 H4 Z M10,20 V14 H14 V20",
    "bills" to "M5,3 L7.3,4.5 L9.7,3 L12,4.5 L14.3,3 L16.7,4.5 L19,3 V21 L16.7,19.5 L14.3,21 L12,19.5 L9.7,21 L7.3,19.5 L5,21 Z M9,9.5 H15 M9,13.5 H15",
    "electricity" to "M13,3 L5,14 H11 L10,21 L19,10 H13 Z",
    "internet" to "M3,9.5 A13,13 0,0 1,21 9.5 M6,13 A8.7,8.7 0,0 1,18 13 M9,16.3 A4.4,4.4 0,0 1,15 16.3 M12,19.5 h.01",
    "phone" to "M7,3 H17 V21 H7 Z M11,18 H13",
    "laptop" to "M5,5 H19 V15 H5 Z M3,19 H21",
    "car" to "M4,16.5 V12 L6,7 H18 L20,12 V16.5 Z M4,12 H20 M6.5,16.5 V19 M17.5,16.5 V19 M7.5,14.3 h.01 M16.5,14.3 h.01",
    "bus" to "M5,4 H19 V17 H5 Z M5,11 H19 M8,17 V20 M16,17 V20 M8.5,14 h.01 M15.5,14 h.01",
    "fuel" to "M5,21 V4 H13 V21 M3.5,21 H14.5 M5,10 H13 M13,13 H15 A1.5,1.5 0,0 1,16.5 14.5 V16.5 A1.75,1.75 0,0 0,20 16.5 V9 L17,6",
    "travel" to "M21,3 L3,10.5 L10,14 L13.5,21 Z M21,3 L10,14",
    "health" to "M12,20 C5,15 3,12 3,8.8 A4.6,4.6 0,0 1,12 7 A4.6,4.6 0,0 1,21 8.8 C21,12 19,15 12,20 Z",
    "fitness" to "M8,12 H16 M5.5,7 H8 V17 H5.5 Z M16,7 H18.5 V17 H16 Z M3,10 V14 M21,10 V14",
    "insurance" to "M12,3 L19.5,6 V11.5 C19.5,16 16.5,19.5 12,21 C7.5,19.5 4.5,16 4.5,11.5 V6 Z M9,12 L11.2,14.2 L15,10",
    "entertainment" to "M3,7 H21 V10 A2,2 0,0 0,21 14 V17 H3 V14 A2,2 0,0 0,3 10 Z M14.5,10 V14",
    "games" to "M8,7 H16 A5,5 0,0 1,16 17 H8 A5,5 0,0 1,8 7 Z M8.5,10 V14 M6.5,12 H10.5 M15,13 h.01 M17,11 h.01",
    "music" to "M9,18 V6 L19,4 V16 M4,18 a2.5,2.5 0,1 0,5 0 a2.5,2.5 0,1 0,-5 0 M14,16 a2.5,2.5 0,1 0,5 0 a2.5,2.5 0,1 0,-5 0",
    "camera" to "M3,8 H7 L9,5 H15 L17,8 H21 V19 H3 Z M8.8,13 a3.2,3.2 0,1 0,6.4 0 a3.2,3.2 0,1 0,-6.4 0",
    "education" to "M12,6.5 C9.5,4.5 6.5,4.5 3,5 V18.5 C6.5,18 9.5,18 12,20 C14.5,18 17.5,18 21,18.5 V5 C17.5,4.5 14.5,4.5 12,6.5 Z M12,6.5 V20",
    "family" to "M8.5,8 a3.5,3.5 0,1 0,7 0 a3.5,3.5 0,1 0,-7 0 M5,20 A7,7 0,0 1,19 20",
    "pets" to "M12,12 C9,12 7,15.5 7,17.5 C7,20 9.5,20 12,19.3 C14.5,20 17,20 17,17.5 C17,15.5 15,12 12,12 Z M3.3,11.5 a1.5,1.5 0,1 0,3 0 a1.5,1.5 0,1 0,-3 0 M7.5,6.5 a1.5,1.5 0,1 0,3 0 a1.5,1.5 0,1 0,-3 0 M13.5,6.5 a1.5,1.5 0,1 0,3 0 a1.5,1.5 0,1 0,-3 0 M17.7,11.5 a1.5,1.5 0,1 0,3 0 a1.5,1.5 0,1 0,-3 0",
    "plants" to "M12,21 V11 M12,14 C7,14 5,11 5,7 C9,7 12,9 12,14 M12,11 C12,7 15,4 19,4 C19,8.5 16.5,11 12,11",
    "work" to "M3,8 H21 V20 H3 Z M8.5,8 V5 H15.5 V8 M3,13 H21",
    "cash" to "M3,6 H21 V18 H3 Z M9.5,12 a2.5,2.5 0,1 0,5 0 a2.5,2.5 0,1 0,-5 0 M6,12 h.01 M18,12 h.01",
    "card" to "M3,6 H21 V18 H3 Z M3,10 H21 M6.5,14.5 H10",
    "bank" to "M3,9 L12,4 L21,9 Z M6,12 V17 M10,12 V17 M14,12 V17 M18,12 V17 M3,20 H21",
    "growth" to "M4,17 L10,11 L13.5,14.5 L20,7 M15,7 H20 V12",
    "star" to "M12,3.5 L14.6,9 L20.5,9.7 L16.1,13.8 L17.3,19.7 L12,16.7 L6.7,19.7 L7.9,13.8 L3.5,9.7 L9.4,9 Z",
    "tag" to "M4,4 H12 L20.5,12.5 L12.5,20.5 L4,12 Z M8,8 h.01",
    "other" to "M4,4 H10 V10 H4 Z M14,4 H20 V10 H14 Z M4,14 H10 V20 H4 Z M14,14 H20 V20 H14 Z",
).mapValues { (name, path) ->
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
        addPathNodes(path), stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
    ).build()
}

private val Emojis = listOf(
    "🍔", "🍕", "🍜", "🍎", "☕", "🍺", "🛒",
    "🛍️", "👗", "💄", "💇", "🎁", "🎉", "❤️",
    "🏠", "💡", "📱", "💻", "🚗", "✈️", "⛽",
    "🎬", "🎮", "🎵", "📚", "⚽", "🐶", "👶",
    "💰", "💼", "📈", "🏦", "💊", "🧾", "🌱",
)

/** Icons for the stock categories (fixed ids), so existing users and old backups get them without editing any row. */
private val StockIcons = mapOf(
    "default-expense-food" to "food", "default-expense-transport" to "car", "default-expense-shopping" to "shopping",
    "default-expense-bills" to "bills", "default-expense-health" to "health",
    "default-expense-entertainment" to "entertainment", "default-expense-other" to "other",
    "default-income-salary" to "cash", "default-income-business" to "work", "default-income-gift" to "gift",
    "default-income-other" to "other",
)

internal fun iconFor(icon: String?, categoryId: String?): String = icon ?: StockIcons[categoryId] ?: "tag"

/** The last emoji in [text], so typing another one replaces the first. Null when there is none. */
internal fun lastEmoji(text: String): String? {
    val chars = BreakIterator.getCharacterInstance().apply { setText(text) }
    var end = chars.last()
    while (true) {
        val start = chars.previous()
        if (start == BreakIterator.DONE) return null
        // Unassigned: emojis newer than this Android version.
        when (Character.getType(text.codePointAt(start)).toByte()) {
            Character.OTHER_SYMBOL, Character.UNASSIGNED -> return text.substring(start, end)
        }
        end = start
    }
}

/** [color] as drawn on a card: lightened in dark mode so it stays readable. Null is uncategorised grey. */
@Composable
internal fun categoryTint(color: Int?): Color = tint(Color(color ?: 0xFF6E7681.toInt()))

@Composable
private fun tint(color: Color) = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) lerp(color, Color.White, 0.35f) else color

/** A rounded tile in a soft tint of [color]. Decorative: the name is always shown next to it. */
@Composable
internal fun IconBadge(painter: Painter?, color: Color, size: Dp, emoji: String = "") {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(color.copy(alpha = if (dark) 0.24f else 0.14f))
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        if (painter != null) {
            Icon(painter, null, Modifier.size(size * 0.56f), tint = tint(color))
        } else {
            BasicText(emoji, style = TextStyle(fontSize = with(LocalDensity.current) { (size * 0.5f).toSp() }), maxLines = 1)
        }
    }
}

@Composable
internal fun CategoryBadge(color: Int?, icon: String?, categoryId: String?, size: Dp = 40.dp) {
    val key = iconFor(icon, categoryId)
    IconBadge(CategoryIcons[key]?.let { rememberVectorPainter(it) }, Color(color ?: 0xFF6E7681.toInt()), size, key)
}

/** For lists and menus; null is "Uncategorised" or "All categories". */
@Composable
internal fun CategoryBadge(category: Category?, size: Dp = 34.dp) =
    CategoryBadge(category?.color, if (category == null) "other" else category.icon, category?.id, size)

/** Choose one of the built-in icons, a suggested emoji, or type any emoji. */
@Composable
internal fun IconPicker(icon: String?, color: Int, onPick: (String?) -> Unit) {
    var tab by remember { mutableIntStateOf(if (icon == null || icon in CategoryIcons) 0 else 1) }
    Segments(listOf("Icons", "Emoji"), tab) { tab = it }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        (if (tab == 0) CategoryIcons.keys.toList() else Emojis).chunked(7).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                row.forEach { key ->
                    val picked = key == icon
                    val shape = RoundedCornerShape(14.dp)
                    Box(
                        Modifier.size(44.dp).clip(shape)
                            .border(2.dp, if (picked) Color(color) else Color.Transparent, shape)
                            .selectable(picked, role = Role.RadioButton) { onPick(key) }
                            .semantics { contentDescription = key },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (picked || tab == 1) CategoryBadge(if (picked) color else null, key, null, 36.dp)
                        else Icon(CategoryIcons.getValue(key), null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    if (tab == 1) {
        OutlinedTextField(
            icon?.takeIf { it !in CategoryIcons }.orEmpty(),
            { onPick(lastEmoji(it)) },
            label = { Text("Or type any emoji") },
            supportingText = { Text("Use the emoji key on your keyboard") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

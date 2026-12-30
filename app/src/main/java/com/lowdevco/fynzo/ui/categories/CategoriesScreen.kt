package com.lowdevco.fynzo.ui.categories

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import com.lowdevco.fynzo.ui.Segments
import com.lowdevco.fynzo.ui.RecordRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.lowdevco.fynzo.ui.PageHeader
import com.lowdevco.fynzo.withDockSpace
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lowdevco.fynzo.data.Category
import com.lowdevco.fynzo.data.CategoryDao
import com.lowdevco.fynzo.data.CategoryType
import com.lowdevco.fynzo.data.now
import com.lowdevco.fynzo.db
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class CategoriesViewModel(private val dao: CategoryDao) : ViewModel() {
    val categories = dao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun save(category: Category) = viewModelScope.launch { dao.upsert(category.copy(updatedAt = now())) }
    fun delete(id: String) = viewModelScope.launch { dao.delete(id) }

    companion object {
        val Factory = viewModelFactory { initializer { CategoriesViewModel(db.categories()) } }
    }
}

private val Palette = listOf(
    0xFF238636, 0xFF1F6FEB, 0xFF8957E5, 0xFFDB61A2,
    0xFFDA3633, 0xFFF0883E, 0xFFD29922, 0xFF6E7681,
).map { it.toInt() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoriesScreen(onBack: () -> Unit, vm: CategoriesViewModel = viewModel(factory = CategoriesViewModel.Factory)) {
    val categories by vm.categories.collectAsStateWithLifecycle()
    var type by rememberSaveable { mutableStateOf(CategoryType.EXPENSE) }
    var viewing by remember { mutableStateOf<Category?>(null) }
    var editing by remember { mutableStateOf<Category?>(null) }
    var deletingCategory by remember { mutableStateOf<Category?>(null) }

    Scaffold(
        topBar = { PageHeader("Categories", onBack, action = "Add", onAction = {
            editing = Category(name = "", type = type, color = Palette.first())
        }) },
    ) { padding ->
        LazyColumn(contentPadding = padding.withDockSpace(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Segments(listOf("Income", "Expense"), type.ordinal, Modifier.padding(horizontal = 16.dp)) { type = CategoryType.entries[it] }
            }
            val list = categories.filter { it.type == type }
            if (list.isNotEmpty()) {
                item {
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        com.lowdevco.fynzo.ui.InsetGroup {
                            list.forEachIndexed { idx, category ->
                                if (idx > 0) com.lowdevco.fynzo.ui.InsetDivider()
                                Row(
                                    Modifier.fillMaxWidth().clickable { viewing = category }.padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    CategoryBadge(category)
                                    Text(category.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                    Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    viewing?.let { category ->
        com.lowdevco.fynzo.ui.FynzoDetailSheet(
            title = category.name,
            heroValue = category.name,
            heroSubtitle = if (category.type == CategoryType.EXPENSE) "Expense category" else "Income category",
            badge = if (category.type == CategoryType.EXPENSE) "Expense" else "Income",
            badgeColor = Color(category.color),
            icon = { CategoryBadge(category, 56.dp) },
            details = listOf(
                "Name" to category.name,
                "Type" to if (category.type == CategoryType.EXPENSE) "Expense" else "Income",
            ),
            onDismiss = { viewing = null },
            onEdit = { viewing = null; editing = category },
            onDelete = { viewing = null; deletingCategory = category },
        )
    }

    deletingCategory?.let { category ->
        com.lowdevco.fynzo.ui.FynzoDeleteDialog(
            title = "Delete ${category.name}?",
            message = "Its transactions become uncategorised and its budgets are removed.",
            onDismiss = { deletingCategory = null },
            onConfirm = { vm.delete(category.id); deletingCategory = null },
        )
    }

    editing?.let { category ->
        CategoryDialog(
            category = category,
            isNew = categories.none { it.id == category.id },
            onDismiss = { editing = null },
            onSave = { vm.save(it); editing = null },
            onDelete = { vm.delete(category.id); editing = null },
        )
    }
}

@Composable
private fun ColorDot(color: Int, modifier: Modifier = Modifier) {
    Box(modifier.size(24.dp).clip(CircleShape).background(Color(color)))
}

@Composable
private fun CategoryDialog(
    category: Category,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (Category) -> Unit,
    onDelete: () -> Unit,
) {
    var name by remember { mutableStateOf(category.name) }
    var color by remember { mutableStateOf(category.color) }
    var icon by remember { mutableStateOf<String?>(iconFor(category.icon, category.id)) }
    var confirmDelete by remember { mutableStateOf(false) }
    val typeLabel = if (category.type == CategoryType.EXPENSE) "expense" else "income"

    com.lowdevco.fynzo.ui.FynzoFormDialog(
        title = if (isNew) "New $typeLabel category" else "Edit category",
        confirmLabel = "Save",
        confirmEnabled = name.isNotBlank(),
        onDismiss = onDismiss,
        onConfirm = { onSave(category.copy(name = name.trim(), color = color, icon = icon)) },
        onDelete = if (!isNew) ({ confirmDelete = true }) else null,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CategoryBadge(color, icon, null, 56.dp)
            OutlinedTextField(
                name,
                { name = it },
                label = { Text("Name") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f),
            )
        }
        IconPicker(icon, color) { icon = it }
        ColorPicker(color) { color = it }
    }

    if (confirmDelete) {
        com.lowdevco.fynzo.ui.FynzoDeleteDialog(
            title = "Delete ${category.name}?",
            message = "Its transactions become uncategorised and its budgets are removed.",
            onDismiss = { confirmDelete = false },
            onConfirm = onDelete,
        )
    }
}

/** Preset swatches plus a custom colour. Lays out as siblings of the form's other fields. */
@Composable
internal fun ColorPicker(color: Int, onPick: (Int) -> Unit) {
    var showCustomPicker by remember { mutableStateOf(color !in Palette) }
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Palette.forEachIndexed { i, c ->
            ColorDot(
                c,
                Modifier
                    .size(36.dp)
                    .border(3.dp, if (c == color && !showCustomPicker) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape)
                    .clickable(role = Role.RadioButton) { onPick(c); showCustomPicker = false }
                    .semantics { contentDescription = "Colour ${i + 1}"; selected = c == color },
            )
        }
        // Custom rainbow swatch button
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(
                    Brush.sweepGradient(
                        listOf(
                            Color(0xFFFF3B30), Color(0xFFFF9500), Color(0xFFFFCC00),
                            Color(0xFF34C759), Color(0xFF007AFF), Color(0xFFAF52DE), Color(0xFFFF3B30),
                        )
                    )
                )
                .border(3.dp, if (showCustomPicker) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape)
                .clickable { showCustomPicker = !showCustomPicker },
            contentAlignment = Alignment.Center,
        ) {
            if (showCustomPicker) {
                Box(Modifier.size(14.dp).clip(CircleShape).background(Color(color)).border(1.5.dp, Color.White, CircleShape))
            } else {
                Icon(Icons.Filled.Add, "Custom color", Modifier.size(18.dp), tint = Color.White)
            }
        }
    }
    if (showCustomPicker) {
        CustomColorPicker(color = color, onChange = onPick)
    }
}

@Composable
private fun CustomColorPicker(color: Int, onChange: (Int) -> Unit) {
    val hsv = remember(color) {
        FloatArray(3).apply { AndroidColor.colorToHSV(color, this) }
    }
    var hue by remember(color) { mutableStateOf(hsv[0]) }
    var sat by remember(color) { mutableStateOf(hsv[1].coerceAtLeast(0.15f)) }
    var value by remember(color) { mutableStateOf(hsv[2].coerceAtLeast(0.2f)) }
    val colors = MaterialTheme.colorScheme
    val hex = remember(color) { String.format("#%06X", 0xFFFFFF and color) }

    fun emit(h: Float = hue, s: Float = sat, v: Float = value) {
        hue = h; sat = s; value = v
        onChange(AndroidColor.HSVToColor(floatArrayOf(h, s, v)))
    }

    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceContainerLow,
        border = com.lowdevco.fynzo.ui.fynzoCardBorder(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(24.dp).clip(CircleShape).background(Color(color)).border(1.dp, colors.outlineVariant, CircleShape))
                Text("Custom color", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                Text(hex, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"), color = colors.onSurfaceVariant)
            }
            // Hue spectrum bar
            val rainbow = remember {
                listOf(
                    Color(0xFFFF0000), Color(0xFFFFFF00), Color(0xFF00FF00),
                    Color(0xFF00FFFF), Color(0xFF0000FF), Color(0xFFFF00FF), Color(0xFFFF0000),
                )
            }
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(26.dp)
                    .clip(CircleShape)
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            emit(h = ((offset.x / size.width).coerceIn(0f, 1f) * 360f))
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures { change, _ ->
                            change.consume()
                            emit(h = ((change.position.x / size.width).coerceIn(0f, 1f) * 360f))
                        }
                    },
            ) {
                drawRect(Brush.horizontalGradient(rainbow))
                val cx = (hue / 360f).coerceIn(0f, 1f) * size.width
                val r = size.height * 0.42f
                drawCircle(Color.White, r, Offset(cx.coerceIn(r, size.width - r), size.height / 2f), style = Stroke(2.5.dp.toPx()))
            }
            Column {
                Text("Saturation", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                Slider(
                    value = sat,
                    onValueChange = { emit(s = it) },
                    valueRange = 0.05f..1f,
                    colors = SliderDefaults.colors(thumbColor = Color(color), activeTrackColor = Color(color)),
                )
                Text("Brightness", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                Slider(
                    value = value,
                    onValueChange = { emit(v = it) },
                    valueRange = 0.15f..1f,
                    colors = SliderDefaults.colors(thumbColor = Color(color), activeTrackColor = Color(color)),
                )
            }
        }
    }
}

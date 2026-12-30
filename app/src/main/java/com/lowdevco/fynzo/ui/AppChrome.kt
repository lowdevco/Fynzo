package com.lowdevco.fynzo.ui

import android.graphics.BitmapFactory
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lowdevco.fynzo.FynzoApp
import com.lowdevco.fynzo.R
import com.lowdevco.fynzo.ui.profile.profilePhoto
import com.lowdevco.fynzo.withDockSpace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val LocalOpenProfile = staticCompositionLocalOf<() -> Unit> { {} }
private val LocalAvatar = compositionLocalOf<@Composable (Dp) -> Unit> { {} }

/** Load once for the entire navigation host. Never display a previous account's bitmap. */
@Composable
internal fun AppChrome(openProfile: () -> Unit, content: @Composable () -> Unit) {
    val app = LocalContext.current.applicationContext as FynzoApp
    val profile by app.settings.profile.collectAsStateWithLifecycle(null)
    val revision by app.photoRevision.collectAsStateWithLifecycle()
    val email = profile?.email
    val photo = key(email, revision) {
        produceState<androidx.compose.ui.graphics.ImageBitmap?>(null) {
            if (email != null) value = withContext(Dispatchers.IO) {
                val file = profilePhoto(app)
                if (file.isFile) BitmapFactory.decodeFile(file.path)?.asImageBitmap() else null
            }
        }.value
    }
    val initial = profile?.name?.trim()?.firstOrNull()?.uppercase()
    val avatar: @Composable (Dp) -> Unit = { size ->
        Box(Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center) {
            when {
                photo != null -> Image(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                initial != null -> Text(initial, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                else -> Icon(Icons.Filled.AccountCircle, null, tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
    CompositionLocalProvider(LocalOpenProfile provides openProfile, LocalAvatar provides avatar, content = content)
}

@Composable
internal fun ProfileAvatar(size: Dp) = LocalAvatar.current(size)

@Composable
internal fun PageHeader(
    title: String,
    onBack: (() -> Unit)? = null,
    showProfile: Boolean = true,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).statusBarsPadding().padding(start = if (onBack == null) 18.dp else 4.dp,
        end = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack == null) {
            Image(painterResource(R.drawable.fynzo_mark), null, Modifier.width(if (title == "Fynzo") 34.dp else 28.dp))
            Spacer(Modifier.width(6.dp))
        } else {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        }
        Text(title, Modifier.weight(1f).semantics { heading() }, fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleLarge, fontSize = if (title == "Fynzo") 26.sp else 21.sp,
            letterSpacing = (-.7).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (action != null && onAction != null) {
            FilledTonalButton(onClick = onAction, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                colors = ButtonDefaults.filledTonalButtonColors(contentColor = MaterialTheme.colorScheme.primary)) {
                Text(action, style = MaterialTheme.typography.labelLarge)
            }
        }
        if (showProfile) {
            IconButton(onClick = LocalOpenProfile.current, modifier = Modifier.semantics {
                contentDescription = "Profile and sync"
            }) { ProfileAvatar(38.dp) }
        }
    }
}

@Composable
internal fun PageColumn(padding: PaddingValues, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())
        .verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 12.dp,
            bottom = padding.withDockSpace().calculateBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
}

@Composable
internal fun fynzoCardBorder(): BorderStroke {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return BorderStroke(
        0.75.dp,
        if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.07f),
    )
}

@Composable
internal fun fynzoHairline(): Color {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return if (dark) Color.White.copy(alpha = 0.07f) else Color.Black.copy(alpha = 0.07f)
}

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = fynzoCardBorder(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
internal fun InsetGroup(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        if (title != null) {
            Text(
                title,
                Modifier.padding(start = 6.dp, bottom = 6.dp),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Surface(
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = fynzoCardBorder(),
        ) {
            Column(content = content)
        }
    }
}

/** A row in an [InsetGroup] with a switch; the whole row toggles. */
@Composable
internal fun SwitchRow(title: String, detail: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
internal fun InsetDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier.padding(horizontal = 16.dp),
        thickness = 0.5.dp,
        color = fynzoHairline(),
    )
}

@Composable
internal fun RecordRow(
    headlineContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    leadingContent: (@Composable () -> Unit)? = null,
    supportingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceContainer,
        border = fynzoCardBorder(),
    ) {
        Row(
            modifier.fillMaxWidth().heightIn(min = 58.dp).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            leadingContent?.invoke()
            Column(Modifier.weight(1f)) {
                ProvideTextStyle(MaterialTheme.typography.titleSmall, headlineContent)
                if (supportingContent != null) CompositionLocalProvider(LocalContentColor provides colors.onSurfaceVariant) {
                    ProvideTextStyle(MaterialTheme.typography.bodySmall, supportingContent)
                }
            }
            if (trailingContent != null) Box(Modifier.widthIn(max = 145.dp)) {
                ProvideTextStyle(
                    MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                    trailingContent,
                )
            }
        }
    }
}

@Composable
internal fun Segments(
    labels: List<String>,
    selected: Int,
    modifier: Modifier = Modifier,
    select: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    val position by animateFloatAsState(selected.toFloat(), label = "segment")
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(if (dark) Color(0xFF17191D) else colors.surfaceVariant)
            .selectableGroup()
            .padding(3.dp)
            .drawBehind {
                val w = size.width / labels.size
                val x = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) size.width - w * (position + 1) else w * position
                drawRoundRect(if (dark) Color(0xFF2A2D34) else Color.White, Offset(x, 0f), Size(w, size.height), CornerRadius(10.dp.toPx()))
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .selectable(active, role = Role.RadioButton, onClick = { select(index) })
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        color = if (active) colors.onSurface else colors.onSurfaceVariant,
                    ),
                    autoSize = TextAutoSize.StepBased(10.sp, 13.sp, 1.sp),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun LoadingPanel(rows: Int = 3) {
    val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "shimmer")
    val alpha by transition.animateFloat(
        initialValue = 0.06f,
        targetValue = 0.14f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = androidx.compose.animation.core.tween(900),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "shimmerAlpha",
    )
    val placeholder = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha)
    Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        InsetGroup {
            repeat(rows) { idx ->
                if (idx > 0) InsetDivider()
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(placeholder))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth(0.55f).height(14.dp).clip(CircleShape).background(placeholder))
                        Box(Modifier.fillMaxWidth(0.35f).height(11.dp).clip(CircleShape).background(placeholder))
                    }
                    Box(Modifier.width(64.dp).height(14.dp).clip(CircleShape).background(placeholder))
                }
            }
        }
    }
}

@Composable
internal fun EmptyPanel(title: String, message: String, icon: Int = R.drawable.ic_wallet, actionLabel: String? = null, onAction: () -> Unit = {}) {
    Box(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Panel {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                EmptyArt(icon)
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                Text(
                    message,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                )
                if (actionLabel != null) {
                    Button(onClick = onAction, shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF007D32), contentColor = Color.White)) {
                        Text(actionLabel, style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
    }
}

/** The page's icon on a small stack of tilted cards, with a few coins around it. */
@Composable
private fun EmptyArt(icon: Int) {
    val green = MaterialTheme.colorScheme.primary
    val tile = RoundedCornerShape(18.dp)
    Box(Modifier.size(width = 168.dp, height = 116.dp).drawBehind {
        drawCircle(green.copy(alpha = 0.07f), size.height / 2)
        listOf(Triple(0.10f, 0.30f, 5f), Triple(0.90f, 0.22f, 7f), Triple(0.86f, 0.80f, 4f), Triple(0.15f, 0.78f, 8f)).forEachIndexed { i, (x, y, r) ->
            drawCircle(if (i % 2 == 0) Color(0xFFF0883E).copy(alpha = 0.75f) else green.copy(alpha = 0.45f), r.dp.toPx(), Offset(size.width * x, size.height * y))
        }
    }, contentAlignment = Alignment.Center) {
        Box(Modifier.offset(x = (-24).dp, y = 3.dp).size(54.dp).rotate(-16f).background(green.copy(alpha = 0.16f), tile))
        Box(Modifier.offset(x = 24.dp, y = 3.dp).size(54.dp).rotate(16f).background(green.copy(alpha = 0.22f), tile))
        Icon(painterResource(icon), null,
            Modifier.size(62.dp).background(MaterialTheme.colorScheme.primaryContainer, tile).padding(16.dp), tint = green)
    }
}

/** Counts from the last shown amount to [target]. Always ends exactly on it; skipped if the phone has animations off. */
@Composable
internal fun animatedAmount(target: Long): Long {
    var shown by remember { mutableLongStateOf(target) }
    LaunchedEffect(target) {
        val from = shown
        if (from != target) androidx.compose.animation.core.animate(0f, 1f, animationSpec = androidx.compose.animation.core.tween(600)) { p, _ ->
            shown = from + ((target - from) * p.toDouble()).toLong()
        }
        shown = target
    }
    return shown
}

@Composable
internal fun Summary(label: String, amount: Long, currency: String) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val gradient = if (dark) listOf(Color(0xFF165632), Color(0xFF01371F))
    else listOf(Color(0xFFE6F8EF), Color(0xFFD2F9E0))
    val borderColor = if (dark) Color(0xFF71EF93).copy(alpha = 0.22f) else Color(0xFF007D32).copy(alpha = 0.14f)
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(gradient))
            .padding(18.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
            )
            BasicText(
                com.lowdevco.fynzo.data.formatAmount(animatedAmount(amount), currency),
                maxLines = 1,
                autoSize = TextAutoSize.StepBased(14.sp, 30.sp, 1.sp),
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                    color = MaterialTheme.colorScheme.onSurface,
                ),
            )
        }
    }
}

/** Apple-style read-only View modal with detail rows and an Edit action. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FynzoDetailSheet(
    title: String,
    heroValue: String,
    heroSubtitle: String? = null,
    heroColor: Color = MaterialTheme.colorScheme.onSurface,
    badge: String? = null,
    badgeColor: Color = MaterialTheme.colorScheme.primary,
    icon: @Composable () -> Unit,
    details: List<Pair<String, String>>,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: (() -> Unit)? = null,
    extraActionLabel: String? = null,
    onExtraAction: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = colors.surfaceContainer,
        scrimColor = Color.Black.copy(alpha = 0.5f),
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 12.dp, bottom = 4.dp)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(colors.onSurface.copy(alpha = 0.22f)),
            )
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (onDelete != null) {
                    TextButton(
                        onClick = onDelete,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text("Delete", color = colors.error, fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    Spacer(Modifier.width(56.dp))
                }
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                TextButton(
                    onClick = onDismiss,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text("Close", color = colors.onSurfaceVariant)
                }
            }

            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                icon()
                Spacer(Modifier.height(4.dp))
                if (badge != null) {
                    Surface(shape = CircleShape, color = badgeColor.copy(alpha = 0.14f)) {
                        Text(
                            badge,
                            Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = badgeColor,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                }
                Text(
                    heroValue,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = heroColor,
                    textAlign = TextAlign.Center,
                )
                if (!heroSubtitle.isNullOrBlank()) {
                    Text(
                        heroSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            val visibleDetails = details.filter { it.second.isNotBlank() }
            if (visibleDetails.isNotEmpty()) {
                InsetGroup {
                    visibleDetails.forEachIndexed { idx, (label, value) ->
                        if (idx > 0) InsetDivider()
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(label, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                            Text(
                                value,
                                Modifier.weight(1f),
                                textAlign = TextAlign.End,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Medium,
                                    fontFeatureSettings = "tnum",
                                ),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (extraActionLabel != null && onExtraAction != null) {
                    FilledTonalButton(
                        onClick = rememberOnce(onExtraAction),
                        modifier = Modifier.weight(1f).height(50.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Text(extraActionLabel, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Button(
                    onClick = onEdit,
                    modifier = Modifier.weight(1f).height(50.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (dark) Color(0xFF007D32) else colors.primary,
                        contentColor = Color.White,
                    ),
                ) {
                    Text("Edit", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** Drops repeat taps within a second: both taps of a double-tap land before the sheet closes. */
@Composable
internal fun rememberOnce(action: () -> Unit): () -> Unit {
    var last by remember { mutableLongStateOf(0L) }
    return {
        val t = android.os.SystemClock.uptimeMillis()
        if (t - last > 1_000) { last = t; action() }
    }
}

/** Apple-style rounded bottom sheet modal for Add and Edit flows. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FynzoFormDialog(
    title: String,
    confirmLabel: String = "Save",
    confirmEnabled: Boolean = true,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    onDelete: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = colors.surfaceContainer,
        scrimColor = Color.Black.copy(alpha = 0.5f),
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 12.dp, bottom = 4.dp)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(colors.onSurface.copy(alpha = 0.22f)),
            )
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (onDelete != null) {
                    TextButton(
                        onClick = onDelete,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text("Delete", color = colors.error, fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    Spacer(Modifier.width(56.dp))
                }
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                TextButton(
                    onClick = onDismiss,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text("Cancel", color = colors.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
            Spacer(Modifier.height(16.dp))
            val haptics = LocalHapticFeedback.current
            Button(
                onClick = rememberOnce { haptics.performHapticFeedback(HapticFeedbackType.Confirm); onConfirm() },
                enabled = confirmEnabled,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (dark) Color(0xFF007D32) else colors.primary,
                    contentColor = Color.White,
                ),
            ) {
                Text(confirmLabel, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Apple-style centered destructive confirmation modal. */
@Composable
internal fun FynzoDeleteDialog(
    title: String,
    message: String,
    confirmLabel: String = "Delete",
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            Modifier.fillMaxWidth().widthIn(max = 320.dp),
            shape = RoundedCornerShape(26.dp),
            color = colors.surfaceContainerHigh,
            border = fynzoCardBorder(),
        ) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(
                    Modifier.padding(horizontal = 22.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(colors.error.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.Delete, null, tint = colors.error, modifier = Modifier.size(22.dp))
                    }
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Text(message, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                }
                HorizontalDivider(thickness = 0.5.dp, color = fynzoHairline())
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    Box(
                        Modifier.weight(1f).clickable(onClick = onDismiss).padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("Cancel", style = MaterialTheme.typography.titleSmall, color = colors.onSurface.copy(alpha = 0.85f))
                    }
                    VerticalDivider(thickness = 0.5.dp, color = fynzoHairline())
                    Box(
                        Modifier.weight(1f).clickable {
                            onDismiss()
                            onConfirm()
                        }.padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(confirmLabel, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = colors.error)
                    }
                }
            }
        }
    }
}

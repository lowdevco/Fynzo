package com.lowdevco.fynzo.ui.privacy

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lowdevco.fynzo.data.PIN_LENGTH
import kotlinx.coroutines.launch

/** Dots and a number pad. Calls [onPin] once all digits are in, then clears. [corner] sits left of the 0. */
@Composable
internal fun PinPad(
    title: String,
    message: String?,
    isError: Boolean = false,
    enabled: Boolean = true,
    corner: (@Composable () -> Unit)? = null,
    onPin: suspend (String) -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    val live = enabled && !checking
    fun press(digit: Char) {
        if (pin.length >= PIN_LENGTH) return
        haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap)
        pin += digit
        if (pin.length == PIN_LENGTH) scope.launch {
            checking = true
            try { onPin(pin) } finally { pin = ""; checking = false }
        }
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            message.orEmpty(),
            Modifier.padding(horizontal = 24.dp, vertical = 8.dp).heightIn(min = 36.dp).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall,
            color = if (isError) colors.error else colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Row(
            Modifier.padding(vertical = 12.dp).clearAndSetSemantics { contentDescription = "${pin.length} of $PIN_LENGTH digits entered" },
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            repeat(PIN_LENGTH) { i ->
                Box(Modifier.size(15.dp).background(if (i < pin.length) colors.primary else Color.Transparent, CircleShape)
                    .border(1.5.dp, if (i < pin.length) colors.primary else colors.outline, CircleShape))
            }
        }
        Spacer(Modifier.height(16.dp))
        for (row in listOf("123", "456", "789")) {
            Row(Modifier.padding(vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                for (digit in row) Key(digit.toString(), live) { press(digit) }
            }
        }
        Row(Modifier.padding(vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Box(Modifier.size(70.dp), contentAlignment = Alignment.Center) { corner?.invoke() }
            Key("0", live) { press('0') }
            Key("⌫", live && pin.isNotEmpty(), "Delete last digit", plain = true) { pin = pin.dropLast(1) }
        }
    }
}

@Composable
private fun Key(label: String, enabled: Boolean, description: String? = null, plain: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.size(70.dp).clip(CircleShape).background(if (plain) Color.Transparent else colors.surfaceVariant)
            .clickable(enabled, role = Role.Button, onClick = onClick)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, Modifier.then(if (description != null) Modifier.clearAndSetSemantics {} else Modifier),
            style = MaterialTheme.typography.headlineSmall, color = colors.onSurface.copy(alpha = if (enabled) 1f else 0.38f))
    }
}

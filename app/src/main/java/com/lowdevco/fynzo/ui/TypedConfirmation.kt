package com.lowdevco.fynzo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlin.random.Random

// An intentionality check, not an authentication credential.
internal class ConfirmationCode {
    val text = "FYNZO" + Random.nextInt(10000, 100000)
    private var used = false

    fun consume(input: String): Boolean {
        if (used || input != text) return false
        used = true
        return true
    }
}

@Composable
internal fun TypedConfirmation(
    title: String,
    description: String,
    action: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val code = remember(title, description) { ConfirmationCode() }
    var input by remember(code) { mutableStateOf("") }
    val colors = MaterialTheme.colorScheme
    val enabled = input == code.text
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            Modifier.fillMaxWidth().widthIn(max = 330.dp),
            shape = RoundedCornerShape(26.dp),
            color = colors.surfaceContainerHigh,
            border = fynzoCardBorder(),
        ) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(colors.error.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.Warning, null, tint = colors.error, modifier = Modifier.size(22.dp))
                    }
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Text(description, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                    Text("Type this code to confirm:", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    Text(code.text, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        label = { Text("Confirmation code") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        isError = input.length >= code.text.length && input != code.text,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                    )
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
                        Modifier.weight(1f).clickable(enabled = enabled) {
                            if (code.consume(input)) {
                                onDismiss()
                                onConfirm()
                            }
                        }.padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            action,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (enabled) colors.error else colors.onSurfaceVariant.copy(alpha = 0.4f),
                        )
                    }
                }
            }
        }
    }
}

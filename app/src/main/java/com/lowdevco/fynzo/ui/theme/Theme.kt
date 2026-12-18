package com.lowdevco.fynzo.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val FynzoGreen = Color(0xFF238636)

@Composable
fun FynzoTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) {
            darkColorScheme(primary = Color(0xFF3FB950), secondary = FynzoGreen)
        } else {
            lightColorScheme(primary = FynzoGreen, secondary = FynzoGreen)
        },
        content = content,
    )
}

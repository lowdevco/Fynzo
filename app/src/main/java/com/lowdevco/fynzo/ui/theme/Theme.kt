package com.lowdevco.fynzo.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.lowdevco.fynzo.data.ThemeMode

private val FynzoGreen = Color(0xFF238636)

/** Whether the app should be dark, from the Settings choice. */
@Composable
fun ThemeMode.isDark() = when (this) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun FynzoTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) {
            darkColorScheme(primary = Color(0xFF3FB950), secondary = FynzoGreen)
        } else {
            lightColorScheme(primary = FynzoGreen, secondary = FynzoGreen)
        },
        content = content,
    )
}

package com.lowdevco.fynzo.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.lowdevco.fynzo.data.ThemeMode

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lowdevco.fynzo.R

val Poppins = FontFamily(
    Font(R.font.poppins_regular),
    Font(R.font.poppins_medium, FontWeight.Medium),
    Font(R.font.poppins_semibold, FontWeight.SemiBold),
    Font(R.font.poppins_bold, FontWeight.Bold),
)

private val type = Typography().run {
    Typography(
        displayLarge = displayLarge.copy(fontFamily = Poppins, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp),
        displayMedium = displayMedium.copy(fontFamily = Poppins, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp),
        displaySmall = displaySmall.copy(fontFamily = Poppins, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp),
        headlineLarge = headlineLarge.copy(fontFamily = Poppins, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp),
        headlineMedium = headlineMedium.copy(fontFamily = Poppins, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp),
        headlineSmall = headlineSmall.copy(fontFamily = Poppins, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp),
        titleLarge = titleLarge.copy(fontFamily = Poppins, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp),
        titleMedium = titleMedium.copy(fontFamily = Poppins, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp),
        titleSmall = titleSmall.copy(fontFamily = Poppins, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp),
        bodyLarge = bodyLarge.copy(fontFamily = Poppins, letterSpacing = 0.sp),
        bodyMedium = bodyMedium.copy(fontFamily = Poppins, letterSpacing = 0.sp),
        bodySmall = bodySmall.copy(fontFamily = Poppins, letterSpacing = 0.sp),
        labelLarge = labelLarge.copy(fontFamily = Poppins, letterSpacing = 0.sp),
        labelMedium = labelMedium.copy(fontFamily = Poppins, letterSpacing = 0.sp),
        labelSmall = labelSmall.copy(fontFamily = Poppins, letterSpacing = 0.sp),
    )
}

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp),
)

private val green = Color(0xFF007D32)
private val mint = Color(0xFFE1F7E8)
private val ink = Color(0xFF101315)
private val forest = Color(0xFF103E28)
private val lime = Color(0xFF71EF93)
private val night = Color(0xFF101114)
private val charcoal = Color(0xFF1C1E22)
private val day = Color(0xFFF8F9FB)

private val light = lightColorScheme(
    primary = green, onPrimary = Color.White, secondary = green, onSecondary = Color.White,
    tertiary = green, primaryContainer = mint, secondaryContainer = mint, tertiaryContainer = mint,
    onPrimaryContainer = forest, onSecondaryContainer = forest, onTertiaryContainer = forest,
    background = day, onBackground = ink, surface = day, onSurface = ink, surfaceTint = green,
    surfaceVariant = Color(0xFFEDF1F0), onSurfaceVariant = Color(0xFF53585E),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color.White, surfaceContainerHigh = Color.White, surfaceContainerHighest = Color.White,
    outline = Color(0xFF81878B), outlineVariant = Color(0xFFE0E4E7), inversePrimary = lime,
)
private val darkPalette = darkColorScheme(
    primary = lime, onPrimary = ink, secondary = lime, onSecondary = ink,
    tertiary = lime, primaryContainer = forest, secondaryContainer = forest, tertiaryContainer = forest,
    onPrimaryContainer = mint, onSecondaryContainer = mint, onTertiaryContainer = mint,
    background = night, onBackground = Color.White, surface = night, onSurface = Color.White, surfaceTint = lime,
    surfaceVariant = Color(0xFF272A30), onSurfaceVariant = Color(0xFFBEC3C9),
    surfaceContainerLowest = night, surfaceContainerLow = charcoal, surfaceContainer = charcoal,
    surfaceContainerHigh = Color(0xFF24272C), surfaceContainerHighest = Color(0xFF2A2D34),
    outline = Color(0xFF898F95), outlineVariant = Color(0xFF2F333B), inversePrimary = green,
    error = Color(0xFFFF453A), onError = Color.White,
)

/** Whether the app should be dark, from the Settings choice. */
@Composable
fun ThemeMode.isDark() = when (this) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun FynzoTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) darkPalette else light, typography = type, shapes = shapes, content = content)
}

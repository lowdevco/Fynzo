package com.lowdevco.fynzo.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf

/** The currency chosen in Settings, provided at the top of the app. */
val LocalCurrency = staticCompositionLocalOf { "INR" }

val appCurrency: String
    @Composable @ReadOnlyComposable get() = LocalCurrency.current

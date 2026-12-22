package com.stockregister.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val Light = lightColorScheme(
    primary = Color(0xFF00695C), onPrimary = Color.White,
    primaryContainer = Color(0xFFB2DFDB), onPrimaryContainer = Color(0xFF00251F),
    secondary = Color(0xFF4A635E), secondaryContainer = Color(0xFFCCE8E1), onSecondaryContainer = Color(0xFF06201B),
    background = Color(0xFFF5F8F7), surface = Color(0xFFF5F8F7),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFECF2F0), surfaceContainerHigh = Color(0xFFE6ECEA),
    surfaceContainerHighest = Color(0xFFE0E6E4), outlineVariant = Color(0xFFD3DCD9),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF80CBC4), onPrimary = Color(0xFF00372F),
    primaryContainer = Color(0xFF005046), onPrimaryContainer = Color(0xFFB2DFDB),
    secondary = Color(0xFFB1CCC5), secondaryContainer = Color(0xFF334B46), onSecondaryContainer = Color(0xFFCCE8E1),
    background = Color(0xFF0F1413), surface = Color(0xFF0F1413),
    surfaceContainerLow = Color(0xFF181D1C), surfaceContainer = Color(0xFF1C2120),
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(20.dp),
)

/** Fixed palette (no dynamic colour) so stock status colours stay recognisable. */
@Composable
fun StockTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Dark else Light, shapes = AppShapes, content = content)
}

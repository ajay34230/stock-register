package com.stockregister.app.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val Light = lightColorScheme(
    primary = Color(0xFF00695C), onPrimary = Color.White,
    primaryContainer = Color(0xFFB2DFDB), onPrimaryContainer = Color(0xFF00251F),
    secondary = Color(0xFF4A635E), secondaryContainer = Color(0xFFCCE8E1), onSecondaryContainer = Color(0xFF06201B),
    background = Color(0xFFF5F8F7), surface = Color(0xFFF5F8F7),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFECF2F0), surfaceContainerHigh = Color(0xFFE6ECEA),
    surfaceContainerHighest = Color(0xFFE0E6E4), onBackground = Color(0xFF171D1B), onSurface = Color(0xFF171D1B),
    onSurfaceVariant = Color(0xFF3F4946), outline = Color(0xFF6F7977), outlineVariant = Color(0xFFB9C5C1),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF80CBC4), onPrimary = Color(0xFF00372F),
    primaryContainer = Color(0xFF005046), onPrimaryContainer = Color(0xFFB2DFDB),
    secondary = Color(0xFFB1CCC5), secondaryContainer = Color(0xFF334B46), onSecondaryContainer = Color(0xFFCCE8E1),
    background = Color(0xFF0F1413), surface = Color(0xFF0F1413),
    surfaceContainerLow = Color(0xFF181D1C), surfaceContainer = Color(0xFF1C2120),
    surfaceContainerHigh = Color(0xFF262B2A), surfaceContainerHighest = Color(0xFF313635),
    onBackground = Color(0xFFDEE4E1), onSurface = Color(0xFFDEE4E1),
    onSurfaceVariant = Color(0xFFBEC9C5), outline = Color(0xFF899390), outlineVariant = Color(0xFF56625E),
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(20.dp),
)

/** Thin edge that keeps cards apart from the page in light and dark. */
@Composable
fun cardBorder() = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))

@Composable
fun Modifier.outlined(): Modifier = border(cardBorder(), MaterialTheme.shapes.medium)

/** Fixed palette (no dynamic colour) so stock status colours stay recognisable. */
@Composable
fun StockTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Dark else Light, shapes = AppShapes, content = content)
}

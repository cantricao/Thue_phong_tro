package com.example.caotri.mapapplication.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

/**
 * Color tokens mirrored from res/values/styles.xml (AppTheme) and legacy DetailLocation XML styling
 * so Compose screens preserve visual parity while XML themes remain in place for MapsActivity.
 */
@Immutable
data class DetailColors(
    val label: Color = Color(0xFFFF0000),
    val value: Color = Color(0xFF0000FF)
)

private val DefaultDetailColors = DetailColors()

val LocalDetailColors = staticCompositionLocalOf { DefaultDetailColors }

private val LightColors = lightColorScheme(
    primary = Color(0xFF008000),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF006400),
    onPrimaryContainer = Color.White,
    secondary = Color(0xFFCD853F),
    onSecondary = Color.White
)

private val AppTypography = Typography(
    bodyLarge = TextStyle(fontSize = 16.sp)
)

@Composable
fun MapAppTheme(
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalDetailColors provides DefaultDetailColors) {
        MaterialTheme(
            colorScheme = LightColors,
            typography = AppTypography,
            content = content
        )
    }
}

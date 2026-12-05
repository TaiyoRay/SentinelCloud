package com.nikhil.sentinelx.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

// 1. Define the global Shape system
private val SentinelShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(16.dp), // Standard for Cards and Vault items
    large = RoundedCornerShape(24.dp)   // For Buttons and Dialogs
)

private val EldenDarkColorScheme = darkColorScheme(
    primary = GoldTarnished,
    onPrimary = BackgroundDeep,
    secondary = GoldDark,
    onSecondary = TextParchment,
    tertiary = CyanGlow,         // Use this for the "magic" glow effects
    background = BackgroundDeep,
    surface = SurfaceStone,
    onBackground = TextParchment,
    onSurface = TextParchment,
    error = CrimsonDied
)

@Composable
fun SentinelXTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = EldenDarkColorScheme,
        typography = Typography,
        // 2. Apply the shapes here
        shapes = SentinelShapes,
        content = content
    )
}
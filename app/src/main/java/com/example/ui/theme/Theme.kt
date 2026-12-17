package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = DarkPinkPrimary,
    onPrimary = PurpleDeep,
    primaryContainer = Color(0xFF831843),
    onPrimaryContainer = PinkSoft,
    secondary = DarkPurpleSecondary,
    onSecondary = PurpleDeep,
    secondaryContainer = Color(0xFF4C1D95),
    onSecondaryContainer = PurpleSoft,
    tertiary = GoldAccent,
    onTertiary = Color.White,
    background = DarkBackground,
    onBackground = Color(0xFFFDF2F8),
    surface = DarkSurface,
    onSurface = Color(0xFFFDF2F8),
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = Color(0xFFE9D5FF),
    outline = Color(0xFF6B21A8),
    error = CoralDanger,
    onError = Color.White
)

private val LightColorScheme = lightColorScheme(
    primary = PinkPrimary,
    onPrimary = Color.White,
    primaryContainer = PinkLightContainer,
    onPrimaryContainer = Color(0xFF831843),
    secondary = PurpleSecondary,
    onSecondary = Color.White,
    secondaryContainer = PurpleSoft,
    onSecondaryContainer = PurpleDeep,
    tertiary = GoldAccent,
    onTertiary = Color.White,
    background = LightBackground,
    onBackground = PurpleDeep,
    surface = LightSurface,
    onSurface = PurpleDeep,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = Color(0xFF5B21B6),
    outline = LightOutline,
    error = CoralDanger,
    onError = Color.White
)

val DuoRunShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun DuoRunTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = DuoRunShapes,
        content = content
    )
}

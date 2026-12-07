package com.liubai.notes.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightScheme = lightColorScheme(
    primary = AccentYellow,
    onPrimary = Color.Black,
    background = Color.White,
    onBackground = Color.Black,
    surface = Color.White,
    onSurface = Color.Black,
    surfaceVariant = GroupedLight,
    onSurfaceVariant = SecondaryGray,
    error = DangerRed,
    onError = Color.White,
    outline = DividerLight
)

private val DarkScheme = darkColorScheme(
    primary = AccentYellow,
    onPrimary = Color.Black,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color.Black,
    onSurface = Color.White,
    surfaceVariant = GroupedDark,
    onSurfaceVariant = SecondaryGray,
    error = DangerRedDark,
    onError = Color.White,
    outline = DividerDark
)

@Composable
fun LiubaiTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkScheme else LightScheme,
        typography = LiubaiTypography,
        content = content
    )
}

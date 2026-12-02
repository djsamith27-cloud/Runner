package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val TempleDarkColorScheme = darkColorScheme(
    primary = TempleGold,
    onPrimary = TempleGoldDeep,
    secondary = TempleCoinGold,
    onSecondary = TempleGoldDeep,
    tertiary = TempleTerracotta,
    background = TempleEspresso,
    onBackground = TempleTextPrimary,
    surface = TempleHudSurface,
    onSurface = TempleTextPrimary,
    surfaceVariant = TempleScrim,
    onSurfaceVariant = TempleTextSecondary,
    outline = TempleStoneBorder
)

@Composable
fun TempleRunnerTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = TempleDarkColorScheme,
        typography = TempleTypography,
        content = content
    )
}

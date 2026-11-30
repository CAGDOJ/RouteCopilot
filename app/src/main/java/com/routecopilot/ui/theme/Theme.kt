package com.routecopilot.ui.theme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val RouteCopilotColors = lightColorScheme(
    primary = Color(0xFF1459DB),
    secondary = Color(0xFF59677C),
    tertiary = Color(0xFFED6508),
    background = Color(0xFFF4F6FA),
    surface = Color.White,
    onPrimary = Color.White,
    onSecondary = Color.White,
    onTertiary = Color.White,
    onBackground = Color(0xFF17243D),
    onSurface = Color(0xFF17243D)
)
@Composable
fun RouteCopilotTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = RouteCopilotColors, typography = Typography, content = content)
}

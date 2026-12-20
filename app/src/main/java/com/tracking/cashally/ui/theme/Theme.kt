package com.tracking.cashally.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Background = Color(0xFF1E1E1E)
val CardSurface = Color(0xFF2A2A2A)
val Primary = Color(0xFF6A1BB1)
val Accent = Color(0xFFA855F7)
val TextPrimary = Color(0xFFE8E8E8)
val TextMuted = Color(0xFF9A9A9A)
val IncomeGreen = Color(0xFF1DB954)
val ExpenseRed = Color(0xFFE5393F)

/** The app is dark only, as in the design. */
private val Colors = darkColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    primaryContainer = Primary,
    onPrimaryContainer = Color.White,
    secondary = Accent,
    onSecondary = Color.White,
    secondaryContainer = Primary,
    onSecondaryContainer = Color.White,
    background = Background,
    onBackground = TextPrimary,
    surface = Background,
    onSurface = TextPrimary,
    surfaceVariant = CardSurface,
    onSurfaceVariant = TextMuted,
    surfaceContainerLowest = Background,
    surfaceContainerLow = CardSurface,
    surfaceContainer = CardSurface,
    surfaceContainerHigh = Color(0xFF303030),
    surfaceContainerHighest = Color(0xFF363636),
    outline = Color(0xFF5A5A5A),
    outlineVariant = Color(0xFF3A3A3A),
    error = ExpenseRed,
    onError = Color.White,
)

@Composable
fun CashAllyTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, content = content)
}

package com.mosstile.studio.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val MossBg = Color(0xFF0C1210)
val MossSurface = Color(0xFF131C19)
val MossSurfaceElevated = Color(0xFF1B2723)
val MossBorder = Color(0xFF283A33)
val MossPrimary = Color(0xFF4ADE99)
val MossPrimaryDark = Color(0xFF1B5E40)
val MossAmber = Color(0xFFF5B759)
val MossError = Color(0xFFFF6B6B)
val MossText = Color(0xFFECF4F0)
val MossTextMuted = Color(0xFF96ADA3)

private val MossDarkColors = darkColorScheme(
    primary = MossPrimary,
    onPrimary = Color(0xFF062115),
    primaryContainer = MossPrimaryDark,
    onPrimaryContainer = Color(0xFFBDF7D8),
    secondary = MossAmber,
    onSecondary = Color(0xFF2B1C04),
    background = MossBg,
    onBackground = MossText,
    surface = MossSurface,
    onSurface = MossText,
    surfaceVariant = MossSurfaceElevated,
    onSurfaceVariant = MossTextMuted,
    outline = MossBorder,
    error = MossError,
    onError = Color(0xFF2A0707)
)

@Composable
fun MossTileTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MossDarkColors,
        content = content
    )
}

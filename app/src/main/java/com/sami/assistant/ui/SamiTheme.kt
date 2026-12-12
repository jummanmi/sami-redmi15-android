package com.sami.assistant.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object SamiColors {
    val DeepBlack = Color(0xFF050A14)
    val DarkNavy = Color(0xFF0B1426)
    val SurfaceNavy = Color(0xFF111D35)
    val BorderNavy = Color(0xFF1E3254)
    val SoftBlue = Color(0xFF38BDF8)
    val CyanGlow = Color(0xFF22D3EE)
    val TextPrimary = Color(0xFFF1F5F9)
    val TextMuted = Color(0xFF94A3B8)
    val DangerRed = Color(0xFFEF4444)
    val SuccessGreen = Color(0xFF10B981)
}

private val SamiColorScheme = darkColorScheme(
    primary = SamiColors.SoftBlue,
    secondary = SamiColors.CyanGlow,
    background = SamiColors.DeepBlack,
    surface = SamiColors.DarkNavy,
    surfaceVariant = SamiColors.SurfaceNavy,
    onPrimary = SamiColors.DeepBlack,
    onBackground = SamiColors.TextPrimary,
    onSurface = SamiColors.TextPrimary,
    error = SamiColors.DangerRed
)

@Composable
fun SamiTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = SamiColorScheme, content = content)
}

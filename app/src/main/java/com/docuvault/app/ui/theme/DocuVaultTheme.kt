package com.docuvault.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object DocuVaultColors {
    val BgApp = Color(0xFF0B0F19)
    val Surface1 = Color(0xFF131B2E)
    val Surface2 = Color(0xFF1E293B)
    val Surface3 = Color(0xFF334155)
    val Primary = Color(0xFF38BDF8)
    val PrimaryDark = Color(0xFF0284C7)
    val AccentGreen = Color(0xFF34D399)
    val AccentAmber = Color(0xFFFBBF24)
    val AccentRose = Color(0xFFF43F5E)
    val AccentPurple = Color(0xFFC084FC)
    val TextMain = Color(0xFFF8FAFC)
    val TextMuted = Color(0xFF94A3B8)
    val TextDim = Color(0xFF64748B)
    val Border = Color(0x2694A3B8)
}

private val DarkColors = darkColorScheme(
    primary = DocuVaultColors.Primary,
    onPrimary = Color(0xFF030712),
    secondary = DocuVaultColors.AccentGreen,
    background = DocuVaultColors.BgApp,
    surface = DocuVaultColors.Surface1,
    surfaceVariant = DocuVaultColors.Surface2,
    onBackground = DocuVaultColors.TextMain,
    onSurface = DocuVaultColors.TextMain,
    error = DocuVaultColors.AccentRose
)

@Composable
fun DocuVaultTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        content = content
    )
}

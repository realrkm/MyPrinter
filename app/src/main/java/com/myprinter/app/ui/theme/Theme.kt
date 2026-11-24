package com.myprinter.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val HpRoyalBlue = Color(0xFF2955E7)
val HpSoftBlueBg = Color(0xFFEEF1F8)
val HpIconTintBg = Color(0xFFE5ECFF)
val HpStatusGreen = Color(0xFF00A859)
val HpWarningAmber = Color(0xFFE67E22)

private val LightColors = lightColorScheme(
    primary = HpRoyalBlue,
    onPrimary = Color.White,
    primaryContainer = HpIconTintBg,
    onPrimaryContainer = Color(0xFF0E2A8A),
    secondary = Color(0xFF4C64B8),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCE4FF),
    onSecondaryContainer = Color(0xFF172863),
    background = HpSoftBlueBg,
    onBackground = Color(0xFF141824),
    surface = Color.White,
    onSurface = Color(0xFF141824),
    surfaceVariant = Color(0xFFF5F7FC),
    onSurfaceVariant = Color(0xFF5A6275),
    outline = Color(0xFFD5DCEB)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7B9CFF),
    onPrimary = Color(0xFF071E68),
    primaryContainer = Color(0xFF1E378C),
    onPrimaryContainer = Color(0xFFDDE5FF),
    secondary = Color(0xFF9EB3FF),
    onSecondary = Color(0xFF122359),
    secondaryContainer = Color(0xFF28396E),
    onSecondaryContainer = Color(0xFFDCE4FF),
    background = Color(0xFF0E121B),
    onBackground = Color(0xFFECEFF7),
    surface = Color(0xFF181E2C),
    onSurface = Color(0xFFECEFF7),
    surfaceVariant = Color(0xFF222A3D),
    onSurfaceVariant = Color(0xFFA7B1C7),
    outline = Color(0xFF343F59)
)

@Composable
fun MyPrinterTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}

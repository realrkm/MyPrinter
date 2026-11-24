package com.myprinter.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.core.view.WindowCompat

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

private val BaseTypography = Typography()
private val CleanSansTypography = Typography(
    displayLarge = BaseTypography.displayLarge.copy(fontFamily = FontFamily.SansSerif),
    displayMedium = BaseTypography.displayMedium.copy(fontFamily = FontFamily.SansSerif),
    displaySmall = BaseTypography.displaySmall.copy(fontFamily = FontFamily.SansSerif),
    headlineLarge = BaseTypography.headlineLarge.copy(fontFamily = FontFamily.SansSerif),
    headlineMedium = BaseTypography.headlineMedium.copy(fontFamily = FontFamily.SansSerif),
    headlineSmall = BaseTypography.headlineSmall.copy(fontFamily = FontFamily.SansSerif),
    titleLarge = BaseTypography.titleLarge.copy(fontFamily = FontFamily.SansSerif),
    titleMedium = BaseTypography.titleMedium.copy(fontFamily = FontFamily.SansSerif),
    titleSmall = BaseTypography.titleSmall.copy(fontFamily = FontFamily.SansSerif),
    bodyLarge = BaseTypography.bodyLarge.copy(fontFamily = FontFamily.SansSerif),
    bodyMedium = BaseTypography.bodyMedium.copy(fontFamily = FontFamily.SansSerif),
    bodySmall = BaseTypography.bodySmall.copy(fontFamily = FontFamily.SansSerif),
    labelLarge = BaseTypography.labelLarge.copy(fontFamily = FontFamily.SansSerif),
    labelMedium = BaseTypography.labelMedium.copy(fontFamily = FontFamily.SansSerif),
    labelSmall = BaseTypography.labelSmall.copy(fontFamily = FontFamily.SansSerif)
)

@Composable
fun MyPrinterTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors
    val view = LocalView.current

    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.setDecorFitsSystemWindows(window, true)
            @Suppress("DEPRECATION")
            window.statusBarColor = colorScheme.background.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = colorScheme.surface.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = CleanSansTypography,
        content = content
    )
}

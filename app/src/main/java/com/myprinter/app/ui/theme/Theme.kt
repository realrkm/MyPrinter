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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.myprinter.app.R

// Exact palette from the HP app reference screenshots
val HpElectricBlue = Color(0xFF3B5BFD)
val HpRoyalBlue = HpElectricBlue
val HpSubtitleBlue = Color(0xFF3454D1)
val HpSoftBlueBg = Color(0xFFEAEAF2)
val HpTopCircleBg = Color(0xFFD8DAE5)
val HpIconTintBg = Color(0xFFE6ECFF)
val HpStatusGreen = Color(0xFF129A52)
val HpWarningAmber = Color(0xFFE07A16)

val HpSansFontFamily = FontFamily(
    Font(R.font.hp_sans_regular, FontWeight.Normal),
    Font(R.font.hp_sans_medium, FontWeight.Medium),
    Font(R.font.hp_sans_semibold, FontWeight.SemiBold),
    Font(R.font.hp_sans_bold, FontWeight.Bold)
)

private val LightColors = lightColorScheme(
    primary = HpElectricBlue,
    onPrimary = Color.White,
    primaryContainer = HpIconTintBg,
    onPrimaryContainer = Color(0xFF132A86),
    secondary = HpSubtitleBlue,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDDE4FF),
    onSecondaryContainer = Color(0xFF182864),
    background = HpSoftBlueBg,
    onBackground = Color(0xFF14161F),
    surface = Color.White,
    onSurface = Color(0xFF14161F),
    surfaceVariant = Color(0xFFF3F4F9),
    onSurfaceVariant = Color(0xFF5A5F72),
    surfaceContainerHighest = Color(0xFFD3D8E6),
    outline = Color(0xFF6E758A),
    outlineVariant = Color(0xFFE2E5F0)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF6B86FF),
    onPrimary = Color(0xFF081B66),
    primaryContainer = Color(0xFF1E3588),
    onPrimaryContainer = Color(0xFFDDE5FF),
    secondary = Color(0xFF9AB0FF),
    onSecondary = Color(0xFF102054),
    secondaryContainer = Color(0xFF26376B),
    onSecondaryContainer = Color(0xFFDDE4FF),
    background = Color(0xFF10131C),
    onBackground = Color(0xFFECEFF7),
    surface = Color(0xFF191E2B),
    onSurface = Color(0xFFECEFF7),
    surfaceVariant = Color(0xFF232A3B),
    onSurfaceVariant = Color(0xFFA3ACC2),
    surfaceContainerHighest = Color(0xFF343D52),
    outline = Color(0xFF8E98B2),
    outlineVariant = Color(0xFF2F384E)
)

private val HpTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = HpSansFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = HpSansFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 23.sp,
        lineHeight = 29.sp,
        letterSpacing = (-0.3).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = HpSansFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.25).sp
    ),
    titleLarge = TextStyle(
        fontFamily = HpSansFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 19.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontFamily = HpSansFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.15).sp
    ),
    titleSmall = TextStyle(
        fontFamily = HpSansFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = HpSansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 21.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = HpSansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 19.sp
    ),
    bodySmall = TextStyle(
        fontFamily = HpSansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp
    ),
    labelLarge = TextStyle(
        fontFamily = HpSansFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontFamily = HpSansFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = HpSansFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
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
        typography = HpTypography,
        content = content
    )
}

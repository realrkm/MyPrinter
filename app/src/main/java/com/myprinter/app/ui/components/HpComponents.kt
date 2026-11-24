package com.myprinter.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.myprinter.app.ui.theme.HpElectricBlue
import com.myprinter.app.ui.theme.HpTopCircleBg

/**
 * Circular soft-gray top bar action button matching the HP app screenshots (+, Bell/Jobs, Back).
 */
@Composable
fun HpCircleIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    containerColor: Color = HpTopCircleBg,
    contentColor: Color = Color(0xFF1C1F2A)
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(containerColor)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = contentColor,
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * Realistic two-tone All-in-One Printer illustration matching the right side of HP's "My Printer" hero card.
 */
@Composable
fun HpHeroPrinterIllustration(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        // Soft drop shadow beneath printer
        drawOval(
            color = Color(0x18141A2E),
            topLeft = Offset(w * 0.08f, h * 0.80f),
            size = Size(w * 0.84f, h * 0.13f)
        )

        // Top scanner lid / ADF unit (slate blue-gray like HP Smart Tank / DeskJet)
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(Color(0xFF6A7B96), Color(0xFF4F5E76))),
            topLeft = Offset(w * 0.14f, h * 0.16f),
            size = Size(w * 0.52f, h * 0.17f),
            cornerRadius = CornerRadius(w * 0.04f, w * 0.04f)
        )
        drawRoundRect(
            color = Color(0xFF394457),
            topLeft = Offset(w * 0.10f, h * 0.29f),
            size = Size(w * 0.80f, h * 0.10f),
            cornerRadius = CornerRadius(w * 0.03f, w * 0.03f)
        )

        // Main white/light-silver chassis
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(Color(0xFFF7F8FC), Color(0xFFE2E5EE))),
            topLeft = Offset(w * 0.06f, h * 0.36f),
            size = Size(w * 0.88f, h * 0.44f),
            cornerRadius = CornerRadius(w * 0.06f, w * 0.06f)
        )
        // Subtle chassis border
        drawRoundRect(
            color = Color(0xFFD0D5E2),
            topLeft = Offset(w * 0.06f, h * 0.36f),
            size = Size(w * 0.88f, h * 0.44f),
            cornerRadius = CornerRadius(w * 0.06f, w * 0.06f),
            style = Stroke(width = 1.2f)
        )

        // Dark lower base band + output slot
        drawRoundRect(
            color = Color(0xFF2B3240),
            topLeft = Offset(w * 0.08f, h * 0.63f),
            size = Size(w * 0.84f, h * 0.17f),
            cornerRadius = CornerRadius(w * 0.04f, w * 0.04f)
        )

        // Center circular badge emblem
        drawCircle(
            color = Color(0xFF8C97AC),
            radius = w * 0.042f,
            center = Offset(w * 0.46f, h * 0.49f)
        )

        // Ink tank window indicator bars on right side of chassis
        val tankColors = listOf(Color(0xFF00A3E0), Color(0xFFE11D74), Color(0xFFFACC15))
        tankColors.forEachIndexed { idx, col ->
            val tx = w * (0.71f + idx * 0.06f)
            drawRoundRect(
                color = Color(0xFF394150),
                topLeft = Offset(tx, h * 0.48f),
                size = Size(w * 0.042f, h * 0.14f),
                cornerRadius = CornerRadius(3f, 3f)
            )
            drawRoundRect(
                color = col,
                topLeft = Offset(tx + 1.5f, h * 0.53f),
                size = Size(w * 0.042f - 3f, h * 0.08f),
                cornerRadius = CornerRadius(2f, 2f)
            )
        }

        // Front output paper tray extension
        drawRoundRect(
            color = Color(0xFF56637A),
            topLeft = Offset(w * 0.24f, h * 0.68f),
            size = Size(w * 0.46f, h * 0.18f),
            cornerRadius = CornerRadius(w * 0.03f, w * 0.03f)
        )
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(w * 0.28f, h * 0.66f),
            size = Size(w * 0.38f, h * 0.11f),
            cornerRadius = CornerRadius(2f, 2f)
        )
    }
}

/**
 * Line-art Wi-Fi Printer illustration matching HP's "Connect to Wi-Fi" setup screen (Screenshot 2).
 */
@Composable
fun HpWifiSetupIllustration(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val lineColor = Color(0xFF7B89A8)
        val stroke = Stroke(width = 3.2f, cap = StrokeCap.Round)

        // Soft circular blue aura behind printer
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFE6ECFF), Color(0x00E6ECFF)),
                center = Offset(w * 0.5f, h * 0.5f),
                radius = w * 0.46f
            ),
            radius = w * 0.46f,
            center = Offset(w * 0.5f, h * 0.5f)
        )

        // Top paper input tray
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(w * 0.31f, h * 0.24f),
            size = Size(w * 0.34f, h * 0.14f),
            cornerRadius = CornerRadius(6f, 6f)
        )
        drawRoundRect(
            color = lineColor,
            topLeft = Offset(w * 0.31f, h * 0.24f),
            size = Size(w * 0.34f, h * 0.14f),
            cornerRadius = CornerRadius(6f, 6f),
            style = stroke
        )

        // Printer main rectangular body
        drawRoundRect(
            color = Color(0xFFF6F8FD),
            topLeft = Offset(w * 0.16f, h * 0.35f),
            size = Size(w * 0.64f, h * 0.34f),
            cornerRadius = CornerRadius(14f, 14f)
        )
        drawRoundRect(
            color = lineColor,
            topLeft = Offset(w * 0.16f, h * 0.35f),
            size = Size(w * 0.64f, h * 0.34f),
            cornerRadius = CornerRadius(14f, 14f),
            style = stroke
        )

        // Output slot & emerging paper sheet
        drawRoundRect(
            color = Color(0xFFDCE4F7),
            topLeft = Offset(w * 0.29f, h * 0.57f),
            size = Size(w * 0.38f, h * 0.12f),
            cornerRadius = CornerRadius(6f, 6f)
        )
        val pagePath = Path().apply {
            moveTo(w * 0.33f, h * 0.61f)
            lineTo(w * 0.63f, h * 0.61f)
            lineTo(w * 0.67f, h * 0.80f)
            lineTo(w * 0.29f, h * 0.80f)
            close()
        }
        drawPath(pagePath, color = Color.White)
        drawPath(pagePath, color = lineColor, style = stroke)
        drawLine(lineColor, Offset(w * 0.36f, h * 0.68f), Offset(w * 0.59f, h * 0.68f), strokeWidth = 2.4f)
        drawLine(lineColor, Offset(w * 0.35f, h * 0.74f), Offset(w * 0.54f, h * 0.74f), strokeWidth = 2.4f)

        // Circular Wi-Fi badge overlapping top-right corner of printer
        val badgeCenter = Offset(w * 0.78f, h * 0.33f)
        val badgeRadius = w * 0.115f
        drawCircle(color = Color.White, radius = badgeRadius, center = badgeCenter)
        drawCircle(color = HpElectricBlue, radius = badgeRadius, center = badgeCenter, style = Stroke(width = 3.5f))

        // 3 Wi-Fi arcs + dot inside badge
        drawArc(
            color = HpElectricBlue,
            startAngle = 220f,
            sweepAngle = 100f,
            useCenter = false,
            topLeft = Offset(badgeCenter.x - badgeRadius * 0.62f, badgeCenter.y - badgeRadius * 0.45f),
            size = Size(badgeRadius * 1.24f, badgeRadius * 1.24f),
            style = Stroke(width = 3f, cap = StrokeCap.Round)
        )
        drawArc(
            color = HpElectricBlue,
            startAngle = 225f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(badgeCenter.x - badgeRadius * 0.38f, badgeCenter.y - badgeRadius * 0.18f),
            size = Size(badgeRadius * 0.76f, badgeRadius * 0.76f),
            style = Stroke(width = 3f, cap = StrokeCap.Round)
        )
        drawCircle(
            color = HpElectricBlue,
            radius = 3.5f,
            center = Offset(badgeCenter.x, badgeCenter.y + badgeRadius * 0.34f)
        )
    }
}

/**
 * Outlined circular bottom-dock button with label underneath, matching HP's "Scan preview" screen (Screenshot 4).
 */
@Composable
fun HpDockCircleButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .border(
                width = 1.dp,
                color = if (enabled) Color(0xFF757A8C) else Color(0xFFC5C9D6),
                shape = CircleShape
            )
            .background(Color.White)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) Color(0xFF222634) else Color(0xFFA5ABB8),
            modifier = Modifier.size(22.dp)
        )
    }
}

/**
 * High-contrast HP-styled toggle switch with clearly visible OFF track, border, and thumb
 * against white cards, dialogs, and bottom sheets.
 */
@Composable
fun HpSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = HpElectricBlue,
            checkedBorderColor = HpElectricBlue,
            uncheckedThumbColor = Color(0xFF474E63),
            uncheckedTrackColor = Color(0xFFD5DAE8),
            uncheckedBorderColor = Color(0xFF6B7388),
            disabledCheckedThumbColor = Color.White.copy(alpha = 0.85f),
            disabledCheckedTrackColor = HpElectricBlue.copy(alpha = 0.45f),
            disabledCheckedBorderColor = HpElectricBlue.copy(alpha = 0.45f),
            disabledUncheckedThumbColor = Color(0xFF8E95A8),
            disabledUncheckedTrackColor = Color(0xFFE7EAF2),
            disabledUncheckedBorderColor = Color(0xFFB5BCCF)
        )
    )
}

/**
 * High-contrast HP-styled checkbox with clearly visible unchecked border against white surfaces.
 */
@Composable
fun HpCheckbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Checkbox(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        colors = CheckboxDefaults.colors(
            checkedColor = HpElectricBlue,
            checkmarkColor = Color.White,
            uncheckedColor = Color(0xFF5A6278)
        )
    )
}

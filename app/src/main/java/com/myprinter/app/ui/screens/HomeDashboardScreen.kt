package com.myprinter.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.FileCopy
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Scanner
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myprinter.app.data.SavedPrinterEntity
import com.myprinter.app.network.SupplyCartridge
import com.myprinter.app.network.WifiDiagnostics
import com.myprinter.app.repository.LivePrinterState
import com.myprinter.app.ui.components.HpCircleIconButton
import com.myprinter.app.ui.components.HpHeroPrinterIllustration
import com.myprinter.app.ui.theme.HpElectricBlue
import com.myprinter.app.ui.theme.HpStatusGreen
import com.myprinter.app.ui.theme.HpSubtitleBlue
import com.myprinter.app.ui.theme.HpTopCircleBg
import com.myprinter.app.ui.theme.HpWarningAmber

@Composable
fun HomeDashboardScreen(
    printers: List<SavedPrinterEntity>,
    activePrinter: SavedPrinterEntity?,
    liveState: LivePrinterState,
    wifiDiagnosticsProvider: () -> WifiDiagnostics,
    onOpenDiscovery: () -> Unit,
    onRefreshPrinter: () -> Unit,
    onSelectPrinter: (Long) -> Unit,
    onUpdateNickname: (SavedPrinterEntity, String) -> Unit,
    onRemovePrinter: (SavedPrinterEntity) -> Unit,
    onPrinterScanClick: () -> Unit,
    onCameraScanClick: () -> Unit,
    onPrintDocumentClick: () -> Unit,
    onPrintPhotoClick: () -> Unit,
    onCopyClick: () -> Unit,
    onShortcutsClick: () -> Unit,
    onPrintDashboardClick: () -> Unit,
    onPrintDiagnosticTestPage: () -> Unit,
    onOpenPrinterSettings: () -> Unit,
    onOpenEwsWebConsole: () -> Unit,
    bottomPadding: PaddingValues
) {
    val context = LocalContext.current
    var showConnectivityDialog by remember { mutableStateOf(false) }
    var showNicknameDialog by remember { mutableStateOf(false) }
    var showSwitcherDialog by remember { mutableStateOf(false) }
    var showReportDialog by remember { mutableStateOf(false) }
    var showRemoveConfirm by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(
            start = 18.dp,
            end = 18.dp,
            top = bottomPadding.calculateTopPadding() + 10.dp,
            bottom = bottomPadding.calculateBottomPadding() + 92.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Top Right Circular Action Pills (+, Refresh, Jobs Bell) matching HP Screenshot 1
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (printers.size > 1) {
                    HpCircleIconButton(
                        icon = Icons.Default.SwapHoriz,
                        contentDescription = "Switch printer",
                        onClick = { showSwitcherDialog = true }
                    )
                    Spacer(Modifier.width(10.dp))
                }
                HpCircleIconButton(
                    icon = Icons.Default.Add,
                    contentDescription = "Add or connect printer",
                    onClick = onOpenDiscovery
                )
                Spacer(Modifier.width(10.dp))
                HpCircleIconButton(
                    icon = Icons.Default.NotificationsNone,
                    contentDescription = "Print activity & alerts",
                    onClick = onPrintDashboardClick
                )
                if (activePrinter != null) {
                    Spacer(Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                            .clickable(onClick = onRefreshPrinter),
                        contentAlignment = Alignment.Center
                    ) {
                        if (liveState.isChecking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = HpElectricBlue
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Refresh status",
                                tint = HpSubtitleBlue,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }
        }

        // 2. Hero "My Printer" Card (Exact HP Screenshot 1 layout: Title + Blue Model + CMYK Capsules + Printer Graphic)
        item {
            HpPrinterHeroCard(
                activePrinter = activePrinter,
                liveState = liveState,
                onConnectClick = onOpenDiscovery,
                onStatusPillClick = { showConnectivityDialog = true }
            )
        }

        // 3. Action Feature Cards (Clean HP rounded white tiles, only for MyPrinter's included features)
        item {
            HpFeatureTileCard(
                title = "Scan",
                subtitle = "Use this printer to scan a file",
                icon = Icons.Default.Scanner,
                onClick = onPrinterScanClick
            )
        }
        item {
            HpFeatureTileCard(
                title = "Camera scan",
                subtitle = "Use your camera to scan smartly",
                icon = Icons.Default.CameraAlt,
                onClick = onCameraScanClick
            )
        }
        item {
            HpFeatureTileCard(
                title = "Print documents",
                subtitle = "Edit, print, save, and share documents",
                icon = Icons.Outlined.Description,
                onClick = onPrintDocumentClick
            )
        }
        item {
            HpFeatureTileCard(
                title = "Print photos",
                subtitle = "Edit, save, and print your memories",
                icon = Icons.Default.PhotoLibrary,
                onClick = onPrintPhotoClick
            )
        }
        item {
            HpFeatureTileCard(
                title = "Copy",
                subtitle = "Scan and print copies in one step",
                icon = Icons.Default.FileCopy,
                onClick = onCopyClick
            )
        }
        item {
            HpFeatureTileCard(
                title = "Shortcuts",
                subtitle = "Speed up repetitive tasks",
                icon = Icons.Default.ElectricBolt,
                onClick = onShortcutsClick
            )
        }
        item {
            HpFeatureTileCard(
                title = "Print dashboard",
                subtitle = "Manage active jobs, supplies, and history",
                icon = Icons.Outlined.Dashboard,
                onClick = onPrintDashboardClick
            )
        }

        // 4. Diagnostics, Personalization, Printer Settings & Product Information (Exact HP Screenshot 6 styling)
        if (activePrinter != null) {
            item {
                Spacer(Modifier.height(2.dp))
                HpSectionGroupCard(title = "Diagnostics") {
                    HpActionRow(
                        icon = Icons.Outlined.Build,
                        title = "Print quality tools",
                        onClick = onPrintDiagnosticTestPage
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    HpActionRow(
                        icon = Icons.Outlined.Language,
                        title = "Printer web console (EWS)",
                        onClick = onOpenEwsWebConsole
                    )
                }
            }

            item {
                HpSectionGroupCard(title = "Personalization") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showNicknameDialog = true }
                            .padding(horizontal = 20.dp, vertical = 15.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Nickname",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = activePrinter.nickname,
                            style = MaterialTheme.typography.bodyMedium,
                            color = HpSubtitleBlue,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit nickname",
                            tint = HpSubtitleBlue,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            item {
                HpSectionGroupCard(title = "Printer Settings") {
                    HpActionRow(
                        icon = Icons.Outlined.Settings,
                        title = "View all",
                        onClick = onOpenPrinterSettings
                    )
                }
            }

            item {
                HpProductInformationCard(
                    printer = activePrinter,
                    onCopyValue = { label, value -> copyToClipboard(context, label, value) },
                    onShowMoreInfo = { showReportDialog = true }
                )
            }

            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    OutlinedButton(
                        onClick = { showRemoveConfirm = true },
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color.White,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    ) {
                        Text("Remove from app", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }

    // Dialogs
    if (showConnectivityDialog) {
        val diag = remember(showConnectivityDialog) { wifiDiagnosticsProvider() }
        AlertDialog(
            onDismissRequest = { showConnectivityDialog = false },
            title = { Text("Connectivity help") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "• Phone Wi-Fi: ${if (diag.isWifiEnabled) "On" else "Off"}\n" +
                            "• Phone LAN IP: ${diag.localIpAddress ?: "Not on Wi-Fi"}\n" +
                            "• Printer IP: ${activePrinter?.ipAddress ?: "Not set"}\n" +
                            "• Status: ${liveState.statusText}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "Make sure your phone and printer are connected to the same Wi-Fi network (or Wi-Fi Direct) and that the printer is awake.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    showConnectivityDialog = false
                    onOpenDiscovery()
                }) { Text("Connect to Wi-Fi") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showConnectivityDialog = false
                    onRefreshPrinter()
                }) { Text("Retry") }
            }
        )
    }

    if (showNicknameDialog && activePrinter != null) {
        var draftName by remember(activePrinter.nickname) { mutableStateOf(activePrinter.nickname) }
        AlertDialog(
            onDismissRequest = { showNicknameDialog = false },
            title = { Text("Edit nickname") },
            text = {
                OutlinedTextField(
                    value = draftName,
                    onValueChange = { draftName = it },
                    label = { Text("Printer nickname") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateNickname(activePrinter, draftName)
                    showNicknameDialog = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showNicknameDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showSwitcherDialog) {
        AlertDialog(
            onDismissRequest = { showSwitcherDialog = false },
            title = { Text("Your printers") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    printers.forEach { p ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    if (p.id == activePrinter?.id) HpElectricBlue else MaterialTheme.colorScheme.outline,
                                    RoundedCornerShape(14.dp)
                                )
                                .clickable {
                                    onSelectPrinter(p.id)
                                    showSwitcherDialog = false
                                }
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text(p.nickname, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${p.modelName} • ${p.ipAddress}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    showSwitcherDialog = false
                    onOpenDiscovery()
                }) { Text("Add printer") }
            },
            dismissButton = {
                TextButton(onClick = { showSwitcherDialog = false }) { Text("Close") }
            }
        )
    }

    if (showReportDialog && activePrinter != null) {
        AlertDialog(
            onDismissRequest = { showReportDialog = false },
            title = { Text("More information and reports") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Model: ${activePrinter.modelName}", fontWeight = FontWeight.Medium)
                    Text("IPv4 Endpoint: ${activePrinter.ipAddress}:${activePrinter.ippPort}${activePrinter.ippPath}")
                    Text("Scanner (eSCL): ${liveState.scannerCapabilities?.baseUrl ?: if (activePrinter.supportsScan) "Available" else "Not detected"}")
                    Text("Color Support: ${if (liveState.supportsColor) "Color & Monochrome" else "Monochrome"}")
                    Text("Two-Sided: ${if (liveState.supportsDuplex) "Automatic Duplex" else "One-sided"}")
                    Text(
                        "Formats: ${liveState.supportedFormats.joinToString().ifBlank { "IPP / PWG-Raster / JPEG" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showReportDialog = false }) { Text("Done") }
            }
        )
    }

    if (showRemoveConfirm && activePrinter != null) {
        AlertDialog(
            onDismissRequest = { showRemoveConfirm = false },
            title = { Text("Remove ${activePrinter.nickname}?") },
            text = { Text("This removes the saved printer and its preferences from the app.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        onRemovePrinter(activePrinter)
                        showRemoveConfirm = false
                    }
                ) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { showRemoveConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun HpPrinterHeroCard(
    activePrinter: SavedPrinterEntity?,
    liveState: LivePrinterState,
    onConnectClick: () -> Unit,
    onStatusPillClick: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (activePrinter == null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onConnectClick)
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Add your printer",
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Connect to Wi-Fi in minutes",
                            style = MaterialTheme.typography.bodyMedium,
                            color = HpSubtitleBlue
                        )
                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = onConnectClick,
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.buttonColors(containerColor = HpElectricBlue)
                        ) {
                            Text("Set up printer")
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    HpHeroPrinterIllustration(modifier = Modifier.size(width = 132.dp, height = 112.dp))
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 14.dp, top = 18.dp, bottom = 18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activePrinter.nickname,
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = activePrinter.modelName,
                            style = MaterialTheme.typography.bodyMedium,
                            color = HpSubtitleBlue,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(16.dp))

                        // Supply Capsules matching HP Screenshot 1 (C M Y K or Tri-Color + Black)
                        val displayBars = remember(liveState.supplies, activePrinter) {
                            buildHpStyleSupplyBars(liveState.supplies, activePrinter)
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            displayBars.forEach { bar ->
                                HpSupplyCapsule(bar)
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Estimated supply levels",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(Modifier.width(8.dp))
                    HpHeroPrinterIllustration(
                        modifier = Modifier.size(width = 136.dp, height = 118.dp)
                    )
                }
            }
        }

        if (activePrinter != null) {
            val isAttention = liveState.isOnline && (
                liveState.statusText.contains("Empty", ignoreCase = true) ||
                    liveState.statusText.contains("Jam", ignoreCase = true) ||
                    liveState.statusText.contains("Open", ignoreCase = true) ||
                    liveState.statusText.contains("Low", ignoreCase = true)
                )

            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .border(
                        width = 1.dp,
                        color = when {
                            !liveState.isOnline -> MaterialTheme.colorScheme.outline
                            isAttention -> HpWarningAmber.copy(alpha = 0.45f)
                            else -> HpStatusGreen.copy(alpha = 0.4f)
                        },
                        shape = RoundedCornerShape(50)
                    )
                    .clickable(onClick = onStatusPillClick)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = when {
                            !liveState.isOnline -> Icons.Default.WifiOff
                            isAttention -> Icons.Default.WarningAmber
                            else -> Icons.Default.CheckCircle
                        },
                        contentDescription = null,
                        tint = when {
                            !liveState.isOnline -> MaterialTheme.colorScheme.onSurfaceVariant
                            isAttention -> HpWarningAmber
                            else -> HpStatusGreen
                        },
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (liveState.isOnline) "${liveState.statusText} • ${activePrinter.ipAddress}"
                        else "Not connected: Get connectivity help",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

private data class HpBarSpec(
    val code: String,
    val color: Color,
    val levelPercent: Int,
    val isTriColorDots: Boolean = false
)

private fun buildHpStyleSupplyBars(
    supplies: List<SupplyCartridge>,
    printer: SavedPrinterEntity
): List<HpBarSpec> {
    if (supplies.size >= 4) {
        return supplies.take(4).map { s ->
            val code = when {
                s.name.contains("cyan", true) -> "C"
                s.name.contains("magenta", true) -> "M"
                s.name.contains("yellow", true) -> "Y"
                else -> "K"
            }
            val col = when (code) {
                "C" -> Color(0xFF00A3E0)
                "M" -> Color(0xFFE11D74)
                "Y" -> Color(0xFFFACC15)
                else -> Color(0xFF111111)
            }
            HpBarSpec(code, col, s.levelPercent)
        }
    }

    // For 2-cartridge printers like HP DeskJet 2700 (Tri-Color CMY + Black K), show C M Y K capsules
    // synced to actual Tri-Color and Black percentages so it matches Screenshot 1's clean aesthetic!
    val colorLevel = supplies.firstOrNull { it.isTriColor || !it.name.contains("black", true) }?.levelPercent
        ?: printer.cachedColorInkLevel.takeIf { it >= 0 } ?: 50
    val blackLevel = supplies.firstOrNull { !it.isTriColor && it.name.contains("black", true) }?.levelPercent
        ?: printer.cachedBlackInkLevel.takeIf { it >= 0 } ?: 60

    return listOf(
        HpBarSpec("C", Color(0xFF00A3E0), colorLevel),
        HpBarSpec("M", Color(0xFFE11D74), colorLevel),
        HpBarSpec("Y", Color(0xFFFACC15), colorLevel),
        HpBarSpec("K", Color(0xFF111111), blackLevel)
    )
}

@Composable
private fun HpSupplyCapsule(spec: HpBarSpec) {
    val fillFraction = (spec.levelPercent.coerceIn(8, 100)) / 100f
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .width(13.dp)
                .height(48.dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0xFFE5E7F0)),
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(fillFraction)
                    .clip(RoundedCornerShape(50))
                    .background(spec.color)
            )
        }
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .size(3.5.dp)
                .clip(CircleShape)
                .background(Color(0xFF1E202B))
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = spec.code,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            color = Color(0xFF1E202B)
        )
    }
}

@Composable
private fun HpFeatureTileCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 17.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(14.dp))
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = HpElectricBlue,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

@Composable
private fun HpSectionGroupCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 12.dp)
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            content()
        }
    }
}

@Composable
private fun HpActionRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(14.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * Exact Product information card from HP Screenshot 6.
 */
@Composable
private fun HpProductInformationCard(
    printer: SavedPrinterEntity,
    onCopyValue: (String, String) -> Unit,
    onShowMoreInfo: () -> Unit
) {
    HpSectionGroupCard(title = "Product information") {
        HpCopyRow(
            label = "Product number",
            value = printer.productNumber.ifBlank { "IPP / eSCL" },
            onCopy = { onCopyValue("Product number", printer.productNumber.ifBlank { printer.modelName }) }
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        HpCopyRow(
            label = "Serial number",
            value = printer.serialNumber.ifBlank { printer.uuid.take(10).uppercase().ifBlank { "—" } },
            onCopy = { onCopyValue("Serial number", printer.serialNumber.ifBlank { printer.uuid }) }
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Printer name", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(2.dp))
                Text(
                    "This is the name you'll see\nin other applications.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = printer.discoveryName.ifBlank { printer.modelName },
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(0.9f)
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        HpCopyRow(
            label = "LAN IP address",
            value = printer.ipAddress,
            onCopy = { onCopyValue("LAN IP address", printer.ipAddress) }
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onShowMoreInfo)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "More information and reports",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            Icon(
                Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun HpCopyRow(label: String, value: String, onCopy: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.width(8.dp))
        IconButton(onClick = onCopy, modifier = Modifier.size(28.dp)) {
            Icon(
                imageVector = Icons.Default.ContentCopy,
                contentDescription = "Copy $label",
                tint = HpElectricBlue,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    if (text.isBlank()) return
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
}

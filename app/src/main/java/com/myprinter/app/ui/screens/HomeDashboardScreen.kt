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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.FileCopy
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Scanner
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.WifiOff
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myprinter.app.data.SavedPrinterEntity
import com.myprinter.app.network.SupplyCartridge
import com.myprinter.app.network.WifiDiagnostics
import com.myprinter.app.repository.LivePrinterState
import com.myprinter.app.ui.theme.HpRoyalBlue
import com.myprinter.app.ui.theme.HpStatusGreen
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
            start = 16.dp,
            end = 16.dp,
            top = bottomPadding.calculateTopPadding() + 12.dp,
            bottom = bottomPadding.calculateBottomPadding() + 88.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Header & Printer Hero Card (HP Smart Layout)
        item {
            PrinterHeroSection(
                activePrinter = activePrinter,
                printerCount = printers.size,
                liveState = liveState,
                onAddOrDiscover = onOpenDiscovery,
                onSwitchPrinter = { showSwitcherDialog = true },
                onRefresh = onRefreshPrinter,
                onConnectivityPillClick = { showConnectivityDialog = true }
            )
        }

        // 2. Primary Action Tiles matching the HP Smart Screenshot
        item {
            FeatureTileCard(
                title = "Scan",
                subtitle = "Use this printer to scan a file to PDF",
                icon = Icons.Default.Scanner,
                onClick = onPrinterScanClick
            )
        }
        item {
            FeatureTileCard(
                title = "Camera scan",
                subtitle = "Use your camera to scan smartly to PDF",
                icon = Icons.Default.CameraAlt,
                onClick = onCameraScanClick
            )
        }
        item {
            FeatureTileCard(
                title = "Print documents",
                subtitle = "Edit, print, save, and share documents",
                icon = Icons.Default.Description,
                onClick = onPrintDocumentClick
            )
        }
        item {
            FeatureTileCard(
                title = "Print photos",
                subtitle = "Fit, crop, and print your memories",
                icon = Icons.Default.PhotoLibrary,
                onClick = onPrintPhotoClick
            )
        }
        item {
            FeatureTileCard(
                title = "Copy",
                subtitle = "Scan from flatbed or camera and print copies",
                icon = Icons.Default.FileCopy,
                onClick = onCopyClick
            )
        }
        item {
            FeatureTileCard(
                title = "Shortcuts",
                subtitle = "Speed up repetitive scan & print tasks",
                icon = Icons.Default.ElectricBolt,
                onClick = onShortcutsClick
            )
        }
        item {
            FeatureTileCard(
                title = "Print dashboard",
                subtitle = "Track active jobs, supplies, and job history",
                icon = Icons.Default.Dashboard,
                onClick = onPrintDashboardClick
            )
        }

        // 3. Diagnostics, Personalization, Printer Settings & Product Information (Bottom sections of HP Smart)
        if (activePrinter != null) {
            item {
                Spacer(Modifier.height(4.dp))
                SectionGroupCard(title = "Diagnostics") {
                    SettingsRowItem(
                        icon = Icons.Default.Build,
                        title = "Print quality tools (Test Page)",
                        subtitle = "Print nozzle & alignment diagnostic sheet",
                        onClick = onPrintDiagnosticTestPage
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    SettingsRowItem(
                        icon = Icons.Default.Language,
                        title = "Printer Hardware Web Console (EWS)",
                        subtitle = "Clean printheads, align ink & Wi-Fi settings",
                        onClick = onOpenEwsWebConsole
                    )
                }
            }

            item {
                SectionGroupCard(title = "Personalization") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showNicknameDialog = true }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Nickname",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = activePrinter.nickname,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit nickname",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            item {
                SectionGroupCard(title = "Printer Settings") {
                    SettingsRowItem(
                        icon = Icons.Default.Settings,
                        title = "View all saved settings",
                        subtitle = "Paper size, color, duplex, scan DPI & IP config",
                        onClick = onOpenPrinterSettings
                    )
                }
            }

            item {
                ProductInformationCard(
                    printer = activePrinter,
                    onCopyValue = { label, value ->
                        copyToClipboard(context, label, value)
                    },
                    onShowMoreInfo = { showReportDialog = true }
                )
            }

            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    OutlinedButton(
                        onClick = { showRemoveConfirm = true },
                        shape = RoundedCornerShape(50)
                    ) {
                        Text("Remove from app")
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
            title = { Text("LAN Wi-Fi Connectivity Help") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "• Phone Wi-Fi Radio: ${if (diag.isWifiEnabled) "Enabled" else "OFF (Turn on Wi-Fi!)"}\n" +
                            "• Phone LAN IP: ${diag.localIpAddress ?: "Not connected to Wi-Fi"}\n" +
                            "• Active Printer IP: ${activePrinter?.ipAddress ?: "None selected"}\n" +
                            "• Status: ${liveState.statusText}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "Tips:\n1. Ensure your phone and printer (e.g. HP DeskJet 2700) are on the same 2.4 GHz / 5 GHz Wi-Fi router, or connect to the printer's Wi-Fi Direct network.\n2. Wake the printer by pressing its Power/Resume button if it entered deep sleep.\n3. Tap 'Scan Wi-Fi LAN' if your router assigned a new IP address.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    showConnectivityDialog = false
                    onOpenDiscovery()
                }) {
                    Text("Scan Wi-Fi LAN")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showConnectivityDialog = false
                    onRefreshPrinter()
                }) {
                    Text("Retry Connection")
                }
            }
        )
    }

    if (showNicknameDialog && activePrinter != null) {
        var draftName by remember(activePrinter.nickname) { mutableStateOf(activePrinter.nickname) }
        AlertDialog(
            onDismissRequest = { showNicknameDialog = false },
            title = { Text("Printer Nickname") },
            text = {
                OutlinedTextField(
                    value = draftName,
                    onValueChange = { draftName = it },
                    label = { Text("Nickname") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateNickname(activePrinter, draftName)
                    showNicknameDialog = false
                }) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNicknameDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showSwitcherDialog) {
        AlertDialog(
            onDismissRequest = { showSwitcherDialog = false },
            title = { Text("Saved Wi-Fi Printers") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    printers.forEach { p ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            tonalElevation = if (p.id == activePrinter?.id) 4.dp else 0.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    if (p.id == activePrinter?.id) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    RoundedCornerShape(12.dp)
                                )
                                .clickable {
                                    onSelectPrinter(p.id)
                                    showSwitcherDialog = false
                                }
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text(p.nickname, fontWeight = FontWeight.Bold)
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
                }) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add Printer")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSwitcherDialog = false }) { Text("Close") }
            }
        )
    }

    if (showReportDialog && activePrinter != null) {
        AlertDialog(
            onDismissRequest = { showReportDialog = false },
            title = { Text("Network & Capability Report") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Model: ${activePrinter.modelName}", fontWeight = FontWeight.SemiBold)
                    Text("IPv4 Address: ${activePrinter.ipAddress}:${activePrinter.ippPort}${activePrinter.ippPath}")
                    Text("Scanner (eSCL): ${liveState.scannerCapabilities?.baseUrl ?: if (activePrinter.supportsScan) "Supported" else "Not detected"}")
                    Text("Color Printing: ${if (liveState.supportsColor) "Yes" else "Monochrome"}")
                    Text("Two-Sided (Duplex): ${if (liveState.supportsDuplex) "Yes" else "Manual / One-sided"}")
                    Text(
                        "Supported Formats: ${liveState.supportedFormats.joinToString().ifBlank { "IPP / PWG-Raster / JPEG" }}",
                        style = MaterialTheme.typography.bodySmall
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
            text = { Text("This removes the saved printer profile from MyPrinter. You can re-add it anytime over Wi-Fi.") },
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
private fun PrinterHeroSection(
    activePrinter: SavedPrinterEntity?,
    printerCount: Int,
    liveState: LivePrinterState,
    onAddOrDiscover: () -> Unit,
    onSwitchPrinter: () -> Unit,
    onRefresh: () -> Unit,
    onConnectivityPillClick: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                Text(
                    text = activePrinter?.nickname ?: "MyPrinter",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = activePrinter?.modelName ?: "No Wi-Fi printer connected yet",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (printerCount > 1) {
                IconButton(onClick = onSwitchPrinter) {
                    Icon(Icons.Default.SwapHoriz, contentDescription = "Switch printer")
                }
            }
            if (activePrinter != null) {
                IconButton(onClick = onRefresh) {
                    if (liveState.isChecking) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh status")
                    }
                }
            }
            Button(
                onClick = onAddOrDiscover,
                shape = RoundedCornerShape(50),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (activePrinter == null) "Connect Printer" else "Scan LAN")
            }
        }

        Spacer(Modifier.height(14.dp))

        if (activePrinter == null) {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Print,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("Connect to a LAN Wi-Fi Printer", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text(
                                "Auto-discovers HP DeskJet, OfficeJet, Canon, Epson, Brother & Mopria printers",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Button(
                        onClick = onAddOrDiscover,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Find & Connect Wi-Fi Printers")
                    }
                }
            }
        } else {
            // Supply Levels Card (modeled directly on the HP Smart top-left ink card)
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.5.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        val supplies = liveState.supplies.ifEmpty {
                            listOf(
                                SupplyCartridge("Tri-Color Ink", activePrinter.cachedColorInkLevel, "#7C4DFF", true),
                                SupplyCartridge("Black Ink", activePrinter.cachedBlackInkLevel, "#212121", false)
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            supplies.take(4).forEach { cartridge ->
                                InkCartridgeGauge(cartridge = cartridge)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        val stamp = if (activePrinter.supplyUpdatedAt > 0L) {
                            "Estimated supply levels • Updated " +
                                SimpleDateFormat("MMM d, HH:mm", Locale.US).format(Date(activePrinter.supplyUpdatedAt))
                        } else {
                            "Estimated supply levels • ${activePrinter.ipAddress}"
                        }
                        Text(
                            text = stamp,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Stylized Printer Illustration Icon on Right
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Print,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Connection Status Pill (matching "Not connected: Get connectivity help" / "Ready" pill)
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 1.dp,
                modifier = Modifier
                    .border(
                        width = 1.dp,
                        color = if (liveState.isOnline) HpStatusGreen.copy(alpha = 0.45f)
                        else MaterialTheme.colorScheme.outline,
                        shape = RoundedCornerShape(50)
                    )
                    .clickable(onClick = onConnectivityPillClick)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (liveState.isOnline) Icons.Default.CheckCircle else Icons.Default.WifiOff,
                        contentDescription = null,
                        tint = if (liveState.isOnline) HpStatusGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (liveState.isOnline) "${liveState.statusText} • ${activePrinter.ipAddress}"
                        else liveState.statusText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
private fun InkCartridgeGauge(cartridge: SupplyCartridge) {
    val fraction = if (cartridge.levelPercent in 0..100) {
        (cartridge.levelPercent / 100f).coerceIn(0.08f, 1f)
    } else {
        0.55f
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .width(24.dp)
                .height(64.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(fraction)
                    .clip(RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp))
                    .background(
                        if (cartridge.isTriColor) {
                            Brush.verticalGradient(
                                listOf(Color(0xFF00B0FF), Color(0xFFE91E63), Color(0xFFFFD600))
                            )
                        } else {
                            Brush.verticalGradient(listOf(Color(0xFF2B2B2B), Color(0xFF111111)))
                        }
                    )
            )
        }
        Spacer(Modifier.height(6.dp))
        // CMY tri-dot or Black dot indicator just like HP Smart
        if (cartridge.isTriColor) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Box(Modifier.size(5.dp).clip(CircleShape).background(Color(0xFF00B0FF)))
                Box(Modifier.size(5.dp).clip(CircleShape).background(Color(0xFFE91E63)))
                Box(Modifier.size(5.dp).clip(CircleShape).background(Color(0xFFFFC400)))
            }
        } else {
            Box(Modifier.size(6.dp).clip(CircleShape).background(Color(0xFF1A1A1A)))
        }
        Text(
            text = if (cartridge.levelPercent >= 0) "${cartridge.levelPercent}%" else "—",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun FeatureTileCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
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
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = HpRoyalBlue,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
    }
}

@Composable
private fun SectionGroupCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            content()
        }
    }
}

@Composable
private fun SettingsRowItem(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ProductInformationCard(
    printer: SavedPrinterEntity,
    onCopyValue: (String, String) -> Unit,
    onShowMoreInfo: () -> Unit
) {
    SectionGroupCard(title = "Product information") {
        CopyableInfoRow(
            label = "Product number",
            value = printer.productNumber.ifBlank { "Standard IPP/eSCL" },
            onCopy = { onCopyValue("Product number", printer.productNumber.ifBlank { printer.modelName }) }
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
        CopyableInfoRow(
            label = "Serial number",
            value = printer.serialNumber.ifBlank { printer.uuid.take(12).ifBlank { "Auto-detected on wake" } },
            onCopy = { onCopyValue("Serial number", printer.serialNumber.ifBlank { printer.uuid }) }
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
        CopyableInfoRow(
            label = "LAN IP address",
            value = printer.ipAddress,
            onCopy = { onCopyValue("IP address", printer.ipAddress) }
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Text("Network discovery name", fontWeight = FontWeight.Medium)
            Text(
                "This is the name you'll see in other applications.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            Text(
                printer.discoveryName.ifBlank { printer.modelName },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onShowMoreInfo)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("More information and reports", modifier = Modifier.weight(1f))
            Icon(Icons.Default.ChevronRight, contentDescription = null)
        }
    }
}

@Composable
private fun CopyableInfoRow(label: String, value: String, onCopy: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
        IconButton(onClick = onCopy, modifier = Modifier.size(32.dp)) {
            Icon(
                Icons.Default.ContentCopy,
                contentDescription = "Copy $label",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(17.dp)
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

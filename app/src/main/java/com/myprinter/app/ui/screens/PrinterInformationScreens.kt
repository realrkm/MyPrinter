package com.myprinter.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.myprinter.app.data.SavedPrinterEntity
import com.myprinter.app.network.PrinterReportKind
import com.myprinter.app.repository.LivePrinterState
import com.myprinter.app.ui.theme.HpElectricBlue
import com.myprinter.app.ui.theme.HpTopCircleBg

/**
 * Pill-shaped top-left back button matching the attached HP screenshots:
 * - "<- Back" on Printer Information
 * - "<- Printer Information" on General, Network, and Reports
 */
@Composable
private fun HpBackPillHeader(
    label: String,
    isRefreshing: Boolean = false,
    onBack: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = HpTopCircleBg,
            modifier = Modifier.clickable(onClick = onBack)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = label,
                    tint = Color(0xFF1E2230),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF1E2230)
                )
            }
        }

        if (isRefreshing) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = HpElectricBlue
            )
        }
    }
}

/**
 * 1) Printer Information Hub Screen (displayed when "More information and reports" is clicked).
 *    - General -> Printer model information and technical details
 *    - Network -> Printer network connection information and settings
 *    - Reports -> Printable printer information and test reports
 */
@Composable
fun PrinterInformationMenuScreen(
    isRefreshing: Boolean,
    onRefreshLatest: () -> Unit,
    onOpenGeneral: () -> Unit,
    onOpenNetwork: () -> Unit,
    onOpenReports: () -> Unit,
    onBack: () -> Unit
) {
    LaunchedEffect(Unit) {
        onRefreshLatest()
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            HpBackPillHeader(label = "Back", isRefreshing = isRefreshing, onBack = onBack)

            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 4.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Printer Information",
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 20.dp)
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    PrinterInfoMenuRow(
                        title = "General",
                        subtitle = "Printer model information and technical details",
                        onClick = onOpenGeneral
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(horizontal = 22.dp)
                    )
                    PrinterInfoMenuRow(
                        title = "Network",
                        subtitle = "Printer network connection information and settings",
                        onClick = onOpenNetwork
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(horizontal = 22.dp)
                    )
                    PrinterInfoMenuRow(
                        title = "Reports",
                        subtitle = "Printable printer information and test reports",
                        onClick = onOpenReports
                    )
                }
            }
        }
    }
}

@Composable
private fun PrinterInfoMenuRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
            contentDescription = null,
            tint = Color(0xFF5A5F72),
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * 1a) General Screen — displays exact live printer model & technical details.
 */
@Composable
fun PrinterGeneralInfoScreen(
    printer: SavedPrinterEntity,
    liveState: LivePrinterState,
    onBackToPrinterInfo: () -> Unit
) {
    val hp = liveState.hpDetails
    val displayBonjourName = hp?.bonjourName?.takeIf { it.isNotBlank() }
        ?: printer.discoveryName.ifBlank { printer.modelName }
    val displayModel = hp?.modelName?.takeIf { it.isNotBlank() } ?: printer.modelName
    val displayHost = hp?.hostName?.takeIf { it.isNotBlank() }
        ?: inferHostnameFallback(displayBonjourName, printer.ipAddress)
    val displayProductNum = hp?.productNumber?.takeIf { it.isNotBlank() }
        ?: printer.productNumber.ifBlank { "—" }
    val displaySerial = hp?.serialNumber?.takeIf { it.isNotBlank() }
        ?: printer.serialNumber.ifBlank { "—" }
    val displayServiceId = hp?.serviceId?.takeIf { it.isNotBlank() } ?: "—"
    val displayFirmware = hp?.firmwareVersion?.takeIf { it.isNotBlank() } ?: "—"
    val displayCountry = hp?.countryRegion?.takeIf { it.isNotBlank() } ?: "—"
    val displayLanguage = hp?.language?.takeIf { it.isNotBlank() } ?: "English"

    val rows = listOf(
        "Name" to displayBonjourName,
        "Status" to liveState.detailedStatusText,
        "Model Name" to displayModel,
        "Connection type" to "Network",
        "Connection status" to if (liveState.isOnline) "Online" else "Offline",
        "IP Address" to printer.ipAddress,
        "Host Name" to displayHost,
        "Product Number" to displayProductNum,
        "Serial Number" to displaySerial,
        "Service ID" to displayServiceId,
        "Firmware Version" to displayFirmware,
        "Country/Region" to displayCountry,
        "Language" to displayLanguage
    )

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            HpBackPillHeader(
                label = "Printer Information",
                isRefreshing = liveState.isChecking,
                onBack = onBackToPrinterInfo
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 24.dp)
            ) {
                item {
                    Card(
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                            Text(
                                text = "General",
                                style = MaterialTheme.typography.headlineSmall,
                                modifier = Modifier.padding(horizontal = 22.dp, vertical = 20.dp)
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            rows.forEach { (label, value) ->
                                HpKeyValueRow(label = label, value = value)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 1b) Network Screen — displays Wireless, Bonjour/IP/SSID/MAC/Host, Ethernet, and Wi-Fi Direct sections.
 */
@Composable
fun PrinterNetworkInfoScreen(
    printer: SavedPrinterEntity,
    liveState: LivePrinterState,
    onBackToPrinterInfo: () -> Unit
) {
    val hp = liveState.hpDetails
    val net = hp?.network
    val bonjourName = net?.bonjourName?.takeIf { it.isNotBlank() }
        ?: hp?.bonjourName?.takeIf { it.isNotBlank() }
        ?: printer.discoveryName.ifBlank { printer.modelName }
    val hostName = net?.hostName?.takeIf { it.isNotBlank() }
        ?: hp?.hostName?.takeIf { it.isNotBlank() }
        ?: inferHostnameFallback(bonjourName, printer.ipAddress)

    val wirelessOn = if (net != null) (if (net.wirelessEnabled) "On" else "Off")
    else (if (liveState.isOnline) "On" else "Off")
    val wirelessStatus = when {
        !liveState.isOnline -> "Disconnected"
        net != null && !net.wirelessConnected -> "Not Connected"
        else -> "Connected"
    }
    val ssidText = net?.ssid.orEmpty().ifBlank { "—" }
    val macText = net?.macAddress.orEmpty()
    val ethernetStatus = if (net?.ethernetConnected == true) "Connected" else "Not Connected"
    val wifiDirectStatus = if (net?.wifiDirectEnabled == true) "On" else "Off"

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            HpBackPillHeader(
                label = "Printer Information",
                isRefreshing = liveState.isChecking,
                onBack = onBackToPrinterInfo
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 24.dp)
            ) {
                item {
                    Card(
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            // Top Title
                            Text(
                                text = "Network",
                                style = MaterialTheme.typography.headlineSmall,
                                modifier = Modifier.padding(horizontal = 22.dp, vertical = 20.dp)
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            // Wireless Header + Toggle Status
                            Text(
                                text = "Wireless",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 14.dp)
                            )
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(horizontal = 22.dp)
                            )
                            HpKeyValueRow(label = "Wireless", value = wirelessOn)

                            // Section break matching Screenshot 1
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .background(MaterialTheme.colorScheme.background)
                            )

                            // Wireless Connection Details
                            Spacer(Modifier.height(4.dp))
                            HpKeyValueRow(label = "Status", value = wirelessStatus)
                            HpKeyValueRow(label = "Bonjour Name", value = bonjourName)
                            HpKeyValueRow(label = "IP Address", value = printer.ipAddress)
                            HpKeyValueRow(label = "Network Name (SSID)", value = ssidText)
                            HpKeyValueRow(label = "MAC Address", value = macText)
                            HpKeyValueRow(label = "Host Name", value = hostName)
                            Spacer(Modifier.height(4.dp))

                            // Section break
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .background(MaterialTheme.colorScheme.background)
                            )

                            // Ethernet Section
                            Text(
                                text = "Ethernet",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 14.dp)
                            )
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(horizontal = 22.dp)
                            )
                            HpKeyValueRow(label = "Status", value = ethernetStatus)

                            // Section break
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .background(MaterialTheme.colorScheme.background)
                            )

                            // Wi-Fi Direct Section
                            Text(
                                text = "Wi-Fi Direct",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 14.dp)
                            )
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(horizontal = 22.dp)
                            )
                            HpKeyValueRow(label = "Status", value = wifiDirectStatus)
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            }
        }
    }
}

/**
 * 1c) Reports Screen — displays all 5 printable reports with circular outlined print action buttons.
 */
@Composable
fun PrinterReportsScreen(
    activePrintingReport: PrinterReportKind?,
    onPrintReport: (PrinterReportKind) -> Unit,
    onBackToPrinterInfo: () -> Unit
) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            HpBackPillHeader(
                label = "Printer Information",
                isRefreshing = activePrintingReport != null,
                onBack = onBackToPrinterInfo
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 24.dp)
            ) {
                item {
                    Card(
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "Reports",
                                style = MaterialTheme.typography.headlineSmall,
                                modifier = Modifier.padding(horizontal = 22.dp, vertical = 20.dp)
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            Text(
                                text = "Print our reports and printer information.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 22.dp, vertical = 18.dp)
                            )
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(horizontal = 22.dp)
                            )

                            val allReports = PrinterReportKind.entries
                            allReports.forEachIndexed { index, report ->
                                HpPrintableReportRow(
                                    report = report,
                                    isBusy = activePrintingReport == report,
                                    enabled = activePrintingReport == null,
                                    onPrintClick = { onPrintReport(report) }
                                )
                                if (index < allReports.lastIndex) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant,
                                        modifier = Modifier.padding(horizontal = 22.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HpPrintableReportRow(
    report: PrinterReportKind,
    isBusy: Boolean,
    enabled: Boolean,
    onPrintClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onPrintClick)
            .padding(horizontal = 22.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = report.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = report.subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(16.dp))
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .border(
                    width = 1.dp,
                    color = if (enabled) Color(0xFF7B8092) else Color(0xFFC5C9D6),
                    shape = CircleShape
                )
                .clickable(enabled = enabled, onClick = onPrintClick),
            contentAlignment = Alignment.Center
        ) {
            if (isBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = HpElectricBlue
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.Print,
                    contentDescription = "Print ${report.title}",
                    tint = Color(0xFF454A5C),
                    modifier = Modifier.size(21.dp)
                )
            }
        }
    }
}

@Composable
private fun HpKeyValueRow(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFF1E2230),
            modifier = Modifier.weight(0.46f)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.54f)
        )
    }
}

private fun inferHostnameFallback(bonjourName: String, ipAddress: String): String {
    val bracketCode = Regex("\\[([A-Za-z0-9]+)]").find(bonjourName)?.groupValues?.getOrNull(1)
    if (!bracketCode.isNullOrBlank()) return "HP$bracketCode"
    return ipAddress
}

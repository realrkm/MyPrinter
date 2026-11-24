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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myprinter.app.network.DiscoveredPrinter
import com.myprinter.app.network.WifiDiagnostics
import com.myprinter.app.ui.components.HpCircleIconButton
import com.myprinter.app.ui.components.HpWifiSetupIllustration
import com.myprinter.app.ui.theme.HpElectricBlue
import com.myprinter.app.ui.theme.HpSubtitleBlue
import com.myprinter.app.ui.theme.HpTopCircleBg

/**
 * Matches HP's "Connect to Wi-Fi" vertical numbered stepper screen (Screenshots 2 & 8).
 */
@Composable
fun PrinterDiscoveryScreen(
    discoveredPrinters: List<DiscoveredPrinter>,
    isScanning: Boolean,
    isProbingManualIp: Boolean,
    wifiDiagnostics: WifiDiagnostics,
    onStartScan: () -> Unit,
    onConnectPrinter: (DiscoveredPrinter) -> Unit,
    onConnectManualIp: (String, String?) -> Unit,
    onBack: () -> Unit
) {
    var selectedDiscovered by remember { mutableStateOf<DiscoveredPrinter?>(null) }
    var showManualEntry by remember { mutableStateOf(false) }
    var manualIp by remember { mutableStateOf(wifiDiagnostics.subnetPrefix?.let { "$it." }.orEmpty()) }
    var customNickname by remember { mutableStateOf("My Printer") }

    LaunchedEffect(Unit) {
        onStartScan()
    }

    LaunchedEffect(discoveredPrinters) {
        if (selectedDiscovered == null && discoveredPrinters.isNotEmpty()) {
            selectedDiscovered = discoveredPrinters.first()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            // Top "<- Exit setup" pill + Refresh button (Screenshot 8)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = HpTopCircleBg,
                    modifier = Modifier.clickable(onClick = onBack)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Exit setup",
                            modifier = Modifier.size(17.dp),
                            tint = Color(0xFF1C1F2A)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Exit setup", style = MaterialTheme.typography.labelMedium, color = Color(0xFF1C1F2A))
                    }
                }

                HpCircleIconButton(
                    icon = Icons.Default.Refresh,
                    contentDescription = "Rescan Wi-Fi",
                    onClick = onStartScan
                )
            }

            Spacer(Modifier.height(12.dp))

            // Main Rounded White Setup Sheet Card (Screenshot 2)
            Card(
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 22.dp, vertical = 20.dp)
                ) {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        item {
                            Text(
                                text = "Connect to Wi-Fi",
                                style = MaterialTheme.typography.headlineSmall,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(14.dp))
                            HpWifiSetupIllustration(
                                modifier = Modifier.size(width = 168.dp, height = 132.dp)
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = if (wifiDiagnostics.isConnectedToWifi)
                                    "Stay on this screen while each step completes.\nPhone connected on ${wifiDiagnostics.localIpAddress ?: "Wi-Fi LAN"}."
                                else "Connect your phone to the same Wi-Fi network as your printer, or enter its IP manually.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(24.dp))
                        }

                        // Step 1: Finding the printer
                        item {
                            val foundAny = discoveredPrinters.isNotEmpty()
                            HpStepperItem(
                                stepNumber = "1",
                                isActive = isScanning && !foundAny,
                                isCompleted = foundAny,
                                title = "Finding the printer",
                                subtitle = when {
                                    foundAny -> "Found ${discoveredPrinters.size} printer${if (discoveredPrinters.size == 1) "" else "s"} on your Wi-Fi network"
                                    isScanning -> "Connecting & scanning LAN..."
                                    else -> "No broadcast reply yet — tap Refresh or enter IP below"
                                },
                                showConnector = true
                            ) {
                                if (discoveredPrinters.isNotEmpty()) {
                                    Column(
                                        modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        discoveredPrinters.forEach { p ->
                                            val isSel = selectedDiscovered?.ipAddress == p.ipAddress
                                            Surface(
                                                shape = RoundedCornerShape(14.dp),
                                                color = if (isSel) Color(0xFFEEF2FF) else MaterialTheme.colorScheme.surfaceVariant,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .border(
                                                        width = if (isSel) 1.5.dp else 1.dp,
                                                        color = if (isSel) HpElectricBlue else MaterialTheme.colorScheme.outline,
                                                        shape = RoundedCornerShape(14.dp)
                                                    )
                                                    .clickable { selectedDiscovered = p }
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(p.modelName, style = MaterialTheme.typography.titleSmall)
                                                        Text(
                                                            "${p.ipAddress} • ${if (p.supportsScan) "Print & Scan" else "Print"}",
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                    if (isSel) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(22.dp)
                                                                .clip(CircleShape)
                                                                .background(HpElectricBlue),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            Icon(
                                                                Icons.Default.Check,
                                                                contentDescription = null,
                                                                tint = Color.White,
                                                                modifier = Modifier.size(14.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Step 2: Configure the printer (or Manual IP)
                        item {
                            HpStepperItem(
                                stepNumber = "2",
                                isActive = selectedDiscovered != null || showManualEntry,
                                isCompleted = false,
                                title = "Configure the printer",
                                subtitle = if (showManualEntry) "Enter printer IPv4 address & nickname"
                                else "Tap to enter IP manually if hidden on router",
                                showConnector = true,
                                onHeaderClick = { showManualEntry = !showManualEntry }
                            ) {
                                if (showManualEntry || (!isScanning && discoveredPrinters.isEmpty())) {
                                    Column(
                                        modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = manualIp,
                                            onValueChange = { manualIp = it },
                                            label = { Text("Printer IP (e.g. 192.168.100.15)") },
                                            singleLine = true,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        OutlinedTextField(
                                            value = customNickname,
                                            onValueChange = { customNickname = it },
                                            label = { Text("Nickname") },
                                            singleLine = true,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }

                        // Step 3: Join the network
                        item {
                            HpStepperItem(
                                stepNumber = "",
                                isActive = false,
                                isCompleted = wifiDiagnostics.isConnectedToWifi,
                                title = "Join the network",
                                subtitle = null,
                                showConnector = true
                            )
                        }

                        // Step 4: Finish connections
                        item {
                            HpStepperItem(
                                stepNumber = "",
                                isActive = isProbingManualIp,
                                isCompleted = false,
                                title = "Finish connections",
                                subtitle = if (isProbingManualIp) "Verifying printer & scanner endpoints..." else null,
                                showConnector = false
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    val canContinueWithDiscovered = selectedDiscovered != null && !showManualEntry
                    val canContinueWithManual = (showManualEntry || discoveredPrinters.isEmpty()) && manualIp.length >= 7

                    if (discoveredPrinters.isNotEmpty()) {
                        TextButton(
                            onClick = { showManualEntry = !showManualEntry },
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text(
                                if (showManualEntry) "Select from discovered printers instead"
                                else "Or connect manually by IP address",
                                color = HpSubtitleBlue
                            )
                        }
                    }

                    Button(
                        onClick = {
                            if (canContinueWithDiscovered && selectedDiscovered != null) {
                                onConnectPrinter(selectedDiscovered!!)
                            } else {
                                onConnectManualIp(manualIp, customNickname)
                            }
                        },
                        enabled = (canContinueWithDiscovered || canContinueWithManual) && !isProbingManualIp,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = HpElectricBlue,
                            disabledContainerColor = Color(0xFFCBD3FC),
                            contentColor = Color.White,
                            disabledContentColor = Color.White
                        ),
                        contentPadding = PaddingValues(vertical = 14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isProbingManualIp) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Connecting...")
                        } else {
                            Text("Continue", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HpStepperItem(
    stepNumber: String,
    isActive: Boolean,
    isCompleted: Boolean,
    title: String,
    subtitle: String?,
    showConnector: Boolean,
    onHeaderClick: (() -> Unit)? = null,
    extraContent: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onHeaderClick != null) Modifier.clickable(onClick = onHeaderClick) else Modifier)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(32.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            isCompleted || isActive -> HpElectricBlue
                            else -> Color.Transparent
                        }
                    )
                    .border(
                        width = 1.2.dp,
                        color = if (isCompleted || isActive) HpElectricBlue else Color(0xFFBDC2D2),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (isCompleted) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                } else if (stepNumber.isNotEmpty()) {
                    Text(
                        text = stepNumber,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isActive) Color.White else Color(0xFF555B6E)
                    )
                }
            }

            if (showConnector) {
                Box(
                    modifier = Modifier
                        .padding(vertical = 4.dp)
                        .width(1.2.dp)
                        .height(if (extraContent != null) 34.dp else 24.dp)
                        .background(Color(0xFFC8CDD9))
                )
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (showConnector) 10.dp else 0.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isActive) HpSubtitleBlue else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (isActive) FontWeight.Medium else FontWeight.Normal
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            extraContent?.invoke()
        }
    }
}

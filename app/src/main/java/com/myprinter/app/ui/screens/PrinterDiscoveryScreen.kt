package com.myprinter.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Scanner
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.myprinter.app.network.DiscoveredPrinter
import com.myprinter.app.network.WifiDiagnostics

@OptIn(ExperimentalMaterial3Api::class)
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
    var manualIp by remember { mutableStateOf(wifiDiagnostics.subnetPrefix?.let { "$it." }.orEmpty()) }
    var customNickname by remember { mutableStateOf("My Printer") }

    LaunchedEffect(Unit) {
        onStartScan()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Connect LAN Wi-Fi Printer") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onStartScan, enabled = !isScanning) {
                        Icon(Icons.Default.Refresh, contentDescription = "Rescan LAN")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = if (wifiDiagnostics.isConnectedToWifi)
                                        "Phone Wi-Fi IP: ${wifiDiagnostics.localIpAddress ?: "Active"}"
                                    else "Wi-Fi not detected — connect your phone to Wi-Fi",
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Scanning mDNS (AirPrint / Mopria / eSCL) & local subnet ${wifiDiagnostics.subnetPrefix ?: "LAN"}.*",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        if (isScanning) {
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            item {
                Text(
                    text = "Discovered Printers on Wi-Fi (${discoveredPrinters.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            if (discoveredPrinters.isEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (isScanning) {
                                CircularProgressIndicator(modifier = Modifier.size(32.dp))
                                Spacer(Modifier.height(10.dp))
                                Text("Searching your Wi-Fi network for printers & scanners...")
                            } else {
                                Text("No printers answered automatic broadcast yet.", fontWeight = FontWeight.Medium)
                                Text(
                                    "Make sure your printer is powered on and connected to the same Wi-Fi network, or enter its IP below.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(10.dp))
                                Button(onClick = onStartScan) { Text("Scan Wi-Fi Again") }
                            }
                        }
                    }
                }
            } else {
                items(discoveredPrinters, key = { it.ipAddress }) { printer ->
                    Card(
                        onClick = { onConnectPrinter(printer) },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.5.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Print,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(32.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(printer.modelName, fontWeight = FontWeight.Bold)
                                Text(
                                    "IP: ${printer.ipAddress} • ${printer.discoveryName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (printer.supportsScan) {
                                    Spacer(Modifier.height(4.dp))
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Default.Scanner, contentDescription = null, modifier = Modifier.size(13.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Print + Scanner Ready", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                            Button(onClick = { onConnectPrinter(printer) }) {
                                Text("Connect")
                            }
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(8.dp))
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Connect Manually by IP Address", fontWeight = FontWeight.Bold)
                        Text(
                            "Works even when Wi-Fi routers block mDNS discovery or when connected via Wi-Fi Direct (typically 192.168.223.1 on HP printers).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = manualIp,
                            onValueChange = { manualIp = it },
                            label = { Text("Printer IP Address (e.g. 192.168.1.45)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = customNickname,
                            onValueChange = { customNickname = it },
                            label = { Text("Nickname") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = { onConnectManualIp(manualIp, customNickname) },
                            enabled = !isProbingManualIp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (isProbingManualIp) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Probing Printer...")
                            } else {
                                Text("Probe & Save Printer")
                            }
                        }
                    }
                }
            }
        }
    }
}

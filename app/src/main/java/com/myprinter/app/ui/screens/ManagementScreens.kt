package com.myprinter.app.ui.screens

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.myprinter.app.data.PrintScanJobEntity
import com.myprinter.app.data.SavedPrinterEntity
import com.myprinter.app.data.ScannedDocumentEntity
import com.myprinter.app.data.ShortcutEntity
import com.myprinter.app.network.WifiNetworkHelper
import com.myprinter.app.pdf.DocumentProcessor
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ScannedDocumentsTabScreen(
    documents: List<ScannedDocumentEntity>,
    onPrintDocument: (File, String) -> Unit,
    onExportDownloads: (ScannedDocumentEntity) -> Unit,
    onDeleteDocument: (ScannedDocumentEntity) -> Unit,
    onStartNewScan: () -> Unit,
    bottomPadding: PaddingValues
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var ocrPreviewDoc by remember { mutableStateOf<ScannedDocumentEntity?>(null) }

    val filtered = remember(documents, searchQuery) {
        if (searchQuery.isBlank()) documents
        else documents.filter {
            it.title.contains(searchQuery, ignoreCase = true) ||
                it.ocrText.contains(searchQuery, ignoreCase = true)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = bottomPadding.calculateTopPadding() + 12.dp,
            bottom = bottomPadding.calculateBottomPadding() + 88.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Scanned PDFs", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "${documents.size} document${if (documents.size == 1) "" else "s"} saved locally",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(onClick = onStartNewScan) {
                    Text("+ New Scan")
                }
            }
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                placeholder = { Text("Search filename or OCR text inside PDFs...") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (filtered.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Default.PictureAsPdf,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text("No scanned PDFs yet", fontWeight = FontWeight.Bold)
                        Text(
                            "Scan documents from your Wi-Fi printer's scanner or camera to create searchable PDFs.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }) { doc ->
                val pdfFile = File(doc.filePath)
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.PictureAsPdf,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(32.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("${doc.title}.pdf", fontWeight = FontWeight.Bold)
                                val kb = (doc.sizeBytes / 1024L).coerceAtLeast(1L)
                                val dateStr = SimpleDateFormat("MMM d, yyyy HH:mm", Locale.US).format(Date(doc.createdAt))
                                Text(
                                    "${doc.pageCount} page${if (doc.pageCount == 1) "" else "s"} • $kb KB • $dateStr",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (doc.hasOcrLayer) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Text(
                                        "OCR",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(onClick = {
                                if (!DocumentProcessor.openPdfExternally(context, pdfFile)) {
                                    onPrintDocument(pdfFile, doc.title)
                                }
                            }) {
                                Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Open")
                            }
                            OutlinedButton(onClick = { DocumentProcessor.sharePdfFile(context, pdfFile) }) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Share")
                            }
                            OutlinedButton(onClick = { onExportDownloads(doc) }) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Downloads")
                            }
                            OutlinedButton(onClick = { onPrintDocument(pdfFile, doc.title) }) {
                                Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Print")
                            }
                            if (doc.ocrText.isNotBlank()) {
                                OutlinedButton(onClick = { ocrPreviewDoc = doc }) {
                                    Icon(Icons.Default.TextSnippet, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("OCR Text")
                                }
                            }
                            IconButton(onClick = { onDeleteDocument(doc) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }

    if (ocrPreviewDoc != null) {
        val d = ocrPreviewDoc!!
        AlertDialog(
            onDismissRequest = { ocrPreviewDoc = null },
            title = { Text("Extracted OCR Text — ${d.title}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(d.ocrText, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("OCR Text", d.ocrText))
                    Toast.makeText(context, "OCR text copied", Toast.LENGTH_SHORT).show()
                    ocrPreviewDoc = null
                }) { Text("Copy Text") }
            },
            dismissButton = {
                TextButton(onClick = { ocrPreviewDoc = null }) { Text("Close") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShortcutsScreen(
    shortcuts: List<ShortcutEntity>,
    onRunShortcut: (ShortcutEntity) -> Unit,
    onCreateShortcut: (String, String, Int, Boolean, Boolean, Boolean) -> Unit,
    onDeleteShortcut: (ShortcutEntity) -> Unit,
    onBack: () -> Unit
) {
    var showCreateDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("1-Tap Shortcuts") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showCreateDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = "New Shortcut")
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(shortcuts, key = { it.id }) { sc ->
                Card(
                    onClick = { onRunShortcut(sc) },
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.ElectricBolt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(30.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(sc.title, fontWeight = FontWeight.Bold)
                            Text(
                                sc.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (sc.actionType == "CUSTOM_SCAN") {
                            IconButton(onClick = { onDeleteShortcut(sc) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete")
                            }
                        }
                        Button(onClick = { onRunShortcut(sc) }) { Text("Run") }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        var title by remember { mutableStateOf("") }
        var colorMode by remember { mutableStateOf("COLOR") }
        var dpi by remember { mutableIntStateOf(300) }
        var autoShare by remember { mutableStateOf(true) }
        var autoPrint by remember { mutableStateOf(false) }
        var ocr by remember { mutableStateOf(true) }

        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("New Custom Scan Shortcut") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Shortcut Name (e.g. Receipt to WhatsApp)") },
                        singleLine = true
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("COLOR", "GRAYSCALE", "BLACK_AND_WHITE").forEach { c ->
                            FilterChip(
                                selected = colorMode == c,
                                onClick = { colorMode = c },
                                label = { Text(c.take(5)) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(150, 300, 600).forEach { d ->
                            FilterChip(selected = dpi == d, onClick = { dpi = d }, label = { Text("$d DPI") })
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Auto-open Share Sheet", Modifier.weight(1f))
                        Switch(checked = autoShare, onCheckedChange = { autoShare = it })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Auto-print Copy", Modifier.weight(1f))
                        Switch(checked = autoPrint, onCheckedChange = { autoPrint = it })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Searchable OCR", Modifier.weight(1f))
                        Switch(checked = ocr, onCheckedChange = { ocr = it })
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onCreateShortcut(title, colorMode, dpi, autoShare, autoPrint, ocr)
                    showCreateDialog = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrintDashboardScreen(
    jobs: List<PrintScanJobEntity>,
    onClearCompleted: () -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Print & Scan Dashboard") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (jobs.isNotEmpty()) {
                        TextButton(onClick = onClearCompleted) { Text("Clear History") }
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (jobs.isEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Text(
                            "No print or scan jobs yet. Jobs you run will appear here with live status.",
                            modifier = Modifier.padding(20.dp)
                        )
                    }
                }
            } else {
                items(jobs, key = { it.id }) { job ->
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("${job.jobType}: ${job.jobTitle}", fontWeight = FontWeight.Bold)
                                Text(
                                    "${job.printerName} • ${job.pageCount} pg • " +
                                        SimpleDateFormat("MMM d, HH:mm", Locale.US).format(Date(job.createdAt)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (job.statusDetail.isNotBlank()) {
                                    Text(job.statusDetail, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = when (job.status) {
                                    "COMPLETED" -> MaterialTheme.colorScheme.secondaryContainer
                                    "FAILED" -> MaterialTheme.colorScheme.errorContainer
                                    else -> MaterialTheme.colorScheme.primaryContainer
                                }
                            ) {
                                Text(
                                    job.status,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrinterSettingsScreen(
    printer: SavedPrinterEntity,
    onSave: (SavedPrinterEntity) -> Unit,
    onOpenEws: () -> Unit,
    onBack: () -> Unit
) {
    var nickname by remember(printer) { mutableStateOf(printer.nickname) }
    var ipAddress by remember(printer) { mutableStateOf(printer.ipAddress) }
    var ippPortText by remember(printer) { mutableStateOf(printer.ippPort.toString()) }
    var ippPath by remember(printer) { mutableStateOf(printer.ippPath) }
    var paperSize by remember(printer) { mutableStateOf(printer.defaultPaperSize) }
    var defaultColor by remember(printer) { mutableStateOf(printer.defaultColor) }
    var defaultDuplex by remember(printer) { mutableStateOf(printer.defaultDuplex) }
    var defaultQuality by remember(printer) { mutableIntStateOf(printer.defaultPrintQuality) }
    var defaultScanDpi by remember(printer) { mutableIntStateOf(printer.defaultScanDpi) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Saved Printer Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Connection & Identity", fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = nickname,
                            onValueChange = { nickname = it },
                            label = { Text("Nickname") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = ipAddress,
                            onValueChange = { ipAddress = it },
                            label = { Text("LAN Wi-Fi IP Address (auto-updates via mDNS if DHCP changes)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = ippPortText,
                                onValueChange = { ippPortText = it },
                                label = { Text("IPP Port") },
                                singleLine = true,
                                modifier = Modifier.weight(0.4f)
                            )
                            OutlinedTextField(
                                value = ippPath,
                                onValueChange = { ippPath = it },
                                label = { Text("IPP Queue Path") },
                                singleLine = true,
                                modifier = Modifier.weight(0.6f)
                            )
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Saved Default Print & Scan Preferences", fontWeight = FontWeight.Bold)

                        Text("Default Paper Size", style = MaterialTheme.typography.bodySmall)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                "iso_a4_210x297mm" to "A4",
                                "na_letter_8.5x11in" to "Letter",
                                "na_legal_8.5x14in" to "Legal",
                                "na_index-4x6_4x6in" to "4×6 Photo"
                            ).forEach { (id, lbl) ->
                                FilterChip(
                                    selected = paperSize == id,
                                    onClick = { paperSize = id },
                                    label = { Text(lbl) }
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Print in Color by default", Modifier.weight(1f))
                            Switch(checked = defaultColor, onCheckedChange = { defaultColor = it })
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Two-Sided (Duplex) by default", Modifier.weight(1f))
                            Switch(checked = defaultDuplex, onCheckedChange = { defaultDuplex = it })
                        }

                        Text("Default Print Quality", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(3 to "Draft", 4 to "Normal", 5 to "Best").forEach { (q, lbl) ->
                                FilterChip(
                                    selected = defaultQuality == q,
                                    onClick = { defaultQuality = q },
                                    label = { Text(lbl) }
                                )
                            }
                        }

                        Text("Default Scanner Resolution", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(150, 200, 300, 600).forEach { dpi ->
                                FilterChip(
                                    selected = defaultScanDpi == dpi,
                                    onClick = { defaultScanDpi = dpi },
                                    label = { Text("$dpi DPI") }
                                )
                            }
                        }

                        Button(
                            onClick = {
                                onSave(
                                    printer.copy(
                                        nickname = nickname.trim().ifBlank { "My Printer" },
                                        ipAddress = ipAddress.trim(),
                                        ippPort = ippPortText.toIntOrNull() ?: 631,
                                        ippPath = ippPath.trim().ifBlank { "/ipp/print" },
                                        defaultPaperSize = paperSize,
                                        defaultColor = defaultColor,
                                        defaultDuplex = defaultDuplex,
                                        defaultPrintQuality = defaultQuality,
                                        defaultScanDpi = defaultScanDpi
                                    )
                                )
                                onBack()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Save Printer Settings")
                        }

                        OutlinedButton(onClick = onOpenEws, modifier = Modifier.fillMaxWidth()) {
                            Text("Open Printer Embedded Web Server (EWS)")
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrinterEwsScreen(
    printerName: String,
    ewsUrl: String,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("$printerName Web Console") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            val host = request?.url?.host.orEmpty()
                            // Strictly restrict EWS WebView navigation to local LAN hosts
                            return !WifiNetworkHelper.isLanHost(host)
                        }
                    }
                    loadUrl(ewsUrl)
                }
            }
        )
    }
}

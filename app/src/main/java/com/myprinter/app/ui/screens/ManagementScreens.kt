package com.myprinter.app.ui.screens

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Uri
import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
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
import com.myprinter.app.ui.components.HpCircleIconButton
import com.myprinter.app.ui.components.HpSwitch
import com.myprinter.app.ui.theme.HpElectricBlue
import com.myprinter.app.ui.theme.HpSubtitleBlue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Scanned PDFs tab styled after HP Screenshot 3 (clean section headings, blue gradient hero card,
 * and white rounded cards with left title/subtitle + blue action links and right thumbnail).
 */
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
    var showSearchBar by remember { mutableStateOf(false) }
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
        // Top-right circular Search + Add Scan buttons (Screenshot 3)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                HpCircleIconButton(
                    icon = Icons.Default.Search,
                    contentDescription = "Search PDFs",
                    onClick = { showSearchBar = !showSearchBar }
                )
                Spacer(Modifier.width(10.dp))
                HpCircleIconButton(
                    icon = Icons.Default.Add,
                    contentDescription = "New Scan",
                    onClick = onStartNewScan
                )
            }
        }

        if (showSearchBar) {
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    placeholder = { Text("Search PDF filenames or OCR text...") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Section Heading + Gradient Feature Banner (styled like Screenshot 3's top banner, strictly for Scanning!)
        item {
            Text(
                text = "Scanned documents",
                style = MaterialTheme.typography.headlineSmall
            )
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF3356F6), Color(0xFF6B85FF), Color(0xFF9AAEFF))
                        )
                    )
                    .clickable(onClick = onStartNewScan)
                    .padding(22.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "WI-FI SCANNER & CAMERA STUDIO",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.88f)
                    )
                    Text(
                        text = "Scan and share in a snap",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Start a new scan →",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White)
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
                            tint = HpElectricBlue,
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text("No scanned PDFs yet", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Documents scanned from your printer or camera appear here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }) { doc ->
                HpScannedDocCard(
                    doc = doc,
                    onOpen = {
                        val f = File(doc.filePath)
                        if (!DocumentProcessor.openPdfExternally(context, f)) {
                            onPrintDocument(f, doc.title)
                        }
                    },
                    onShare = { DocumentProcessor.sharePdfFile(context, File(doc.filePath)) },
                    onPrint = { onPrintDocument(File(doc.filePath), doc.title) },
                    onDownloads = { onExportDownloads(doc) },
                    onViewOcr = if (doc.ocrText.isNotBlank()) ({ ocrPreviewDoc = doc }) else null,
                    onDelete = { onDeleteDocument(doc) }
                )
            }
        }
    }

    if (ocrPreviewDoc != null) {
        val d = ocrPreviewDoc!!
        AlertDialog(
            onDismissRequest = { ocrPreviewDoc = null },
            title = { Text("OCR text — ${d.title}") },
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
                }) { Text("Copy") }
            },
            dismissButton = {
                TextButton(onClick = { ocrPreviewDoc = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun HpScannedDocCard(
    doc: ScannedDocumentEntity,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onPrint: () -> Unit,
    onDownloads: () -> Unit,
    onViewOcr: (() -> Unit)?,
    onDelete: () -> Unit
) {
    var thumb by remember(doc.filePath) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(doc.filePath) {
        thumb = withContext(Dispatchers.IO) {
            DocumentProcessor.renderPdfPreviewBitmap(File(doc.filePath), 0, maxWidthPx = 280)
        }
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpen)
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("${doc.title}.pdf", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(2.dp))
                val kb = (doc.sizeBytes / 1024L).coerceAtLeast(1L)
                val dateStr = SimpleDateFormat("MMM d • HH:mm", Locale.US).format(Date(doc.createdAt))
                Text(
                    "${doc.pageCount} page${if (doc.pageCount == 1) "" else "s"} • $kb KB • $dateStr",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Share",
                        style = MaterialTheme.typography.labelMedium,
                        color = HpSubtitleBlue,
                        modifier = Modifier.clickable(onClick = onShare)
                    )
                    Text(
                        "Print",
                        style = MaterialTheme.typography.labelMedium,
                        color = HpSubtitleBlue,
                        modifier = Modifier.clickable(onClick = onPrint)
                    )
                    Text(
                        "Save copy",
                        style = MaterialTheme.typography.labelMedium,
                        color = HpSubtitleBlue,
                        modifier = Modifier.clickable(onClick = onDownloads)
                    )
                    if (onViewOcr != null) {
                        Text(
                            "OCR",
                            style = MaterialTheme.typography.labelMedium,
                            color = HpSubtitleBlue,
                            modifier = Modifier.clickable(onClick = onViewOcr)
                        )
                    }
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(horizontalAlignment = Alignment.End) {
                IconButton(onClick = onDelete, modifier = Modifier.size(26.dp)) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = "Delete",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .size(width = 62.dp, height = 80.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    if (thumb != null) {
                        Image(
                            bitmap = thumb!!.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            Icons.Default.PictureAsPdf,
                            contentDescription = null,
                            tint = HpElectricBlue
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HpSubScreenHeader(
    title: String,
    onBack: () -> Unit,
    trailing: (@Composable () -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 10.dp)
            .height(42.dp)
    ) {
        HpCircleIconButton(
            icon = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "Back",
            onClick = onBack,
            modifier = Modifier.align(Alignment.CenterStart)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.align(Alignment.Center)
        )
        if (trailing != null) {
            Box(modifier = Modifier.align(Alignment.CenterEnd)) {
                trailing()
            }
        }
    }
}

@Composable
fun ShortcutsScreen(
    shortcuts: List<ShortcutEntity>,
    onRunShortcut: (ShortcutEntity) -> Unit,
    onCreateShortcut: (String, String, Int, Boolean, Boolean, Boolean) -> Unit,
    onDeleteShortcut: (ShortcutEntity) -> Unit,
    onBack: () -> Unit
) {
    var showCreateDialog by remember { mutableStateOf(false) }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            HpSubScreenHeader(
                title = "Shortcuts",
                onBack = onBack,
                trailing = {
                    HpCircleIconButton(
                        icon = Icons.Default.Add,
                        contentDescription = "New Shortcut",
                        onClick = { showCreateDialog = true }
                    )
                }
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(shortcuts, key = { it.id }) { sc ->
                    Card(
                        onClick = { onRunShortcut(sc) },
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.ElectricBolt,
                                    contentDescription = null,
                                    tint = HpElectricBlue
                                )
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(sc.title, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    sc.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (sc.actionType == "CUSTOM_SCAN") {
                                IconButton(onClick = { onDeleteShortcut(sc) }) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        var title by remember { mutableStateOf("") }
        var colorMode by remember { mutableStateOf("COLOR") }
        var dpi by remember { mutableIntStateOf(600) }
        var autoShare by remember { mutableStateOf(true) }
        var autoPrint by remember { mutableStateOf(false) }
        var ocr by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Create shortcut") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Shortcut name") },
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
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(150, 200, 300, 600).forEach { d ->
                            FilterChip(selected = dpi == d, onClick = { dpi = d }, label = { Text("$d DPI") })
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Auto-share PDF", Modifier.weight(1f))
                        HpSwitch(checked = autoShare, onCheckedChange = { autoShare = it })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Auto-print copy", Modifier.weight(1f))
                        HpSwitch(checked = autoPrint, onCheckedChange = { autoPrint = it })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Searchable OCR", Modifier.weight(1f))
                        HpSwitch(checked = ocr, onCheckedChange = { ocr = it })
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

@Composable
fun PrintDashboardScreen(
    activePrinter: SavedPrinterEntity?,
    liveState: com.myprinter.app.repository.LivePrinterState,
    isCancelingJob: Boolean,
    jobs: List<PrintScanJobEntity>,
    onRefreshStatusAndPool: () -> Unit,
    onCancelPoolJob: (com.myprinter.app.repository.PrinterPoolJob) -> Unit,
    onCancelAllPoolJobs: () -> Unit,
    onClearCompleted: () -> Unit,
    onBack: () -> Unit
) {
    // Poll live printer status and hardware print pool every 4 seconds while dashboard is open
    LaunchedEffect(activePrinter?.id) {
        if (activePrinter != null) {
            while (true) {
                onRefreshStatusAndPool()
                kotlinx.coroutines.delay(4_000L)
            }
        }
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            HpSubScreenHeader(
                title = "Print dashboard",
                onBack = onBack,
                trailing = if (jobs.isNotEmpty()) ({
                    TextButton(onClick = onClearCompleted) { Text("Clear", color = HpSubtitleBlue) }
                }) else null
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Live Current Printer Status Card
                if (activePrinter != null) {
                    item {
                        Card(
                            shape = RoundedCornerShape(22.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(activePrinter.nickname, style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            "${activePrinter.modelName} • ${activePrinter.ipAddress}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = if (liveState.isOnline) Color(0xFFE7F6EE) else MaterialTheme.colorScheme.surfaceVariant
                                    ) {
                                        Text(
                                            text = if (liveState.isOnline) "Online" else "Offline",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (liveState.isOnline) Color(0xFF129A52) else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                Text(
                                    text = "Current Status: ${liveState.detailedStatusText}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )

                                if (liveState.supplies.isNotEmpty()) {
                                    val inkSummary = liveState.supplies.joinToString(" • ") { s ->
                                        if (s.levelPercent >= 0) "${s.name}: ${s.levelPercent}%" else s.name
                                    }
                                    Text(
                                        text = inkSummary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedButton(
                                        onClick = onRefreshStatusAndPool,
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(if (liveState.isChecking) "Checking..." else "Refresh status")
                                    }
                                    if (liveState.activePoolJobs.isNotEmpty()) {
                                        Button(
                                            onClick = onCancelAllPoolJobs,
                                            enabled = !isCancelingJob,
                                            shape = RoundedCornerShape(50),
                                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(if (isCancelingJob) "Canceling..." else "Cancel all (${liveState.activePoolJobs.size})")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 2. Active Printer Pool (Spool Queue) Card with per-job Cancel
                    item {
                        Card(
                            shape = RoundedCornerShape(22.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Active printer pool (${liveState.activePoolJobs.size})",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                if (liveState.activePoolJobs.isEmpty()) {
                                    Text(
                                        text = "No active or queued print jobs in the printer pool.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    liveState.activePoolJobs.forEach { pJob ->
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(pJob.title, style = MaterialTheme.typography.titleSmall)
                                                    Text(
                                                        "${pJob.stateLabel} • ${pJob.subtitle}",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                Spacer(Modifier.width(10.dp))
                                                OutlinedButton(
                                                    onClick = { onCancelPoolJob(pJob) },
                                                    enabled = !isCancelingJob,
                                                    shape = RoundedCornerShape(50),
                                                    colors = ButtonDefaults.outlinedButtonColors(
                                                        contentColor = MaterialTheme.colorScheme.error
                                                    )
                                                ) {
                                                    Text("Cancel")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. App & Printer Job History
                item {
                    Text(
                        text = "Recent job history",
                        style = MaterialTheme.typography.titleMedium
                    )
                }

                if (jobs.isEmpty()) {
                    item {
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White)
                        ) {
                            Text(
                                "No recent print or scan history recorded yet.",
                                modifier = Modifier.padding(22.dp),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                } else {
                    items(jobs, key = { it.id }) { job ->
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("${job.jobType} • ${job.jobTitle}", style = MaterialTheme.typography.titleSmall)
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
                                        "FAILED", "CANCELED" -> MaterialTheme.colorScheme.errorContainer
                                        else -> MaterialTheme.colorScheme.primaryContainer
                                    }
                                ) {
                                    Text(
                                        job.status,
                                        style = MaterialTheme.typography.labelSmall,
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
}

@Composable
fun PrinterSettingsScreen(
    printer: SavedPrinterEntity,
    onSave: (SavedPrinterEntity) -> Unit,
    onOpenEws: (String) -> Unit,
    onBack: () -> Unit
) {
    var nickname by remember(printer) { mutableStateOf(printer.nickname) }
    var ipAddress by remember(printer) { mutableStateOf(printer.ipAddress) }
    var ewsUrl by remember(printer) { mutableStateOf(printer.resolvedEwsUrl()) }
    var ippPortText by remember(printer) { mutableStateOf(printer.ippPort.toString()) }
    var ippPath by remember(printer) { mutableStateOf(printer.ippPath) }
    var paperSize by remember(printer) { mutableStateOf(printer.defaultPaperSize) }
    var defaultColor by remember(printer) { mutableStateOf(printer.defaultColor) }
    var defaultDuplex by remember(printer) { mutableStateOf(printer.defaultDuplex) }
    var defaultQuality by remember(printer) { mutableIntStateOf(printer.defaultPrintQuality) }
    var defaultScanDpi by remember(printer) { mutableIntStateOf(printer.defaultScanDpi) }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            HpSubScreenHeader(title = "Printer settings", onBack = onBack)
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.White)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Connection & identity", style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(
                                value = nickname,
                                onValueChange = { nickname = it },
                                label = { Text("Nickname") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = ipAddress,
                                onValueChange = { newIp ->
                                    val prevHttps = "https://${ipAddress.trim()}/"
                                    val prevHttp = "http://${ipAddress.trim()}/"
                                    ipAddress = newIp
                                    if (ewsUrl.isBlank() || ewsUrl == prevHttps || ewsUrl == prevHttp) {
                                        ewsUrl = "https://${newIp.trim()}/"
                                    }
                                },
                                label = { Text("LAN Wi-Fi IP Address") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = ewsUrl,
                                onValueChange = { ewsUrl = it },
                                label = { Text("Embedded Web Server (EWS) URL") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = ippPortText,
                                    onValueChange = { ippPortText = it },
                                    label = { Text("Port") },
                                    singleLine = true,
                                    modifier = Modifier.weight(0.38f)
                                )
                                OutlinedTextField(
                                    value = ippPath,
                                    onValueChange = { ippPath = it },
                                    label = { Text("IPP Queue Path") },
                                    singleLine = true,
                                    modifier = Modifier.weight(0.62f)
                                )
                            }
                        }
                    }
                }

                item {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.White)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Saved default preferences", style = MaterialTheme.typography.titleMedium)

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
                                HpSwitch(checked = defaultColor, onCheckedChange = { defaultColor = it })
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Two-Sided (Duplex) by default", Modifier.weight(1f))
                                HpSwitch(checked = defaultDuplex, onCheckedChange = { defaultDuplex = it })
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
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(150, 200, 300, 600).forEach { dpi ->
                                    FilterChip(
                                        selected = defaultScanDpi == dpi,
                                        onClick = { defaultScanDpi = dpi },
                                        label = { Text("$dpi DPI") }
                                    )
                                }
                            }

                            Spacer(Modifier.height(4.dp))
                            val normalizedSettingsEws = WifiNetworkHelper.normalizePrinterEwsUrl(
                                rawUrl = ewsUrl,
                                ipAddress = ipAddress.trim(),
                                preferHttps = !ewsUrl.trim().startsWith("http://", ignoreCase = true)
                            )
                            Button(
                                onClick = {
                                    onSave(
                                        printer.copy(
                                            nickname = nickname.trim().ifBlank { "My Printer" },
                                            ipAddress = ipAddress.trim(),
                                            ewsUrl = normalizedSettingsEws,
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
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(containerColor = HpElectricBlue),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Save settings")
                            }

                            OutlinedButton(
                                onClick = { onOpenEws(normalizedSettingsEws) },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Open printer web console (EWS)")
                            }
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PrinterEwsScreen(
    printerName: String,
    ewsUrl: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var currentUrl by remember(ewsUrl) { mutableStateOf(ewsUrl) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    // Bind process routing to the active Wi-Fi LAN interface while viewing the printer's local EWS
    // so WebView reaches local HTTPS printer IPs (e.g. https://192.168.100.15/) even if mobile data is active.
    DisposableEffect(context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val wifiNet = WifiNetworkHelper.findWifiNetwork(context)
        if (cm != null && wifiNet != null) {
            runCatching { cm.bindProcessToNetwork(wifiNet) }
        }
        onDispose {
            runCatching { cm?.bindProcessToNetwork(null) }
        }
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            HpSubScreenHeader(
                title = "$printerName console",
                onBack = onBack,
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HpCircleIconButton(
                            icon = Icons.Default.Refresh,
                            contentDescription = "Reload EWS",
                            onClick = { webViewRef?.reload() }
                        )
                        HpCircleIconButton(
                            icon = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = "Open EWS in browser",
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl)).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                    )
                                }.onFailure {
                                    Toast.makeText(context, "Unable to open browser", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                    }
                }
            )

            // Active printer EWS HTTPS address bar
            Surface(
                shape = RoundedCornerShape(50),
                color = Color.White,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = if (currentUrl.startsWith("https://", ignoreCase = true)) Color(0xFF129A52)
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = currentUrl,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                }
            }

            if (loadProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { loadProgress / 100f },
                    color = HpElectricBlue,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        webViewRef = this
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                loadProgress = newProgress
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val targetUri = request?.url ?: return true
                                val host = targetUri.host.orEmpty()
                                return if (WifiNetworkHelper.isLanHost(host)) {
                                    currentUrl = targetUri.toString()
                                    false
                                } else {
                                    true
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (!url.isNullOrBlank()) {
                                    currentUrl = url
                                }
                            }

                            @SuppressLint("WebViewClientOnReceivedSslError")
                            override fun onReceivedSslError(
                                view: WebView?,
                                handler: SslErrorHandler?,
                                error: SslError?
                            ) {
                                val sslHost = runCatching {
                                    Uri.parse(error?.url.orEmpty()).host.orEmpty()
                                }.getOrDefault("").ifBlank {
                                    runCatching { Uri.parse(ewsUrl).host.orEmpty() }.getOrDefault("")
                                }
                                if (WifiNetworkHelper.isLanHost(sslHost)) {
                                    handler?.proceed()
                                } else {
                                    handler?.cancel()
                                }
                            }
                        }
                        loadUrl(ewsUrl)
                    }
                },
                update = { webView ->
                    webViewRef = webView
                    if (webView.url == null && ewsUrl.isNotBlank()) {
                        webView.loadUrl(ewsUrl)
                    }
                }
            )
        }
    }
}

package com.myprinter.app.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.myprinter.app.data.SavedPrinterEntity
import com.myprinter.app.pdf.DocumentProcessor
import com.myprinter.app.ui.components.HpCheckbox
import com.myprinter.app.ui.components.HpCircleIconButton
import com.myprinter.app.ui.components.HpSwitch
import com.myprinter.app.ui.theme.HpElectricBlue
import com.myprinter.app.ui.theme.HpStatusGreen
import com.myprinter.app.ui.theme.HpTopCircleBg
import com.myprinter.app.viewmodel.PrintStudioUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Matches HP's "Print preview" screen (Screenshot 5):
 * - Top circular Back button, centered "Print preview", top-right soft-gray "Pick" / "Done" pill
 * - Framed white paper sheet centered in upper preview stage
 * - Rounded white bottom sheet with top drag handle, Printer (green dot + >), Copies (- 1 +),
 *   Paper Size (>), More Options, and full-width blue "Print" pill button.
 */
@Composable
fun PrintPreviewScreen(
    printers: List<SavedPrinterEntity>,
    activePrinter: SavedPrinterEntity?,
    isPrinterOnline: Boolean,
    state: PrintStudioUiState,
    onPickUri: (Uri) -> Unit,
    onSelectPrinter: (Long) -> Unit,
    onOpenDiscovery: () -> Unit,
    onUpdateConfig: ((PrintStudioUiState) -> PrintStudioUiState) -> Unit,
    onPrintNow: () -> Unit,
    onBack: () -> Unit
) {
    var previewPageIdx by remember { mutableIntStateOf(0) }
    var renderedPreview by remember { mutableStateOf<Bitmap?>(null) }
    var showPaperMenu by remember { mutableStateOf(false) }
    var showPrinterPicker by remember { mutableStateOf(false) }
    var showMoreOptionsDialog by remember { mutableStateOf(false) }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            previewPageIdx = 0
            onPickUri(uri)
        }
    }

    val launchFilePicker = {
        val types = if (state.isPhotoMode) {
            arrayOf("image/*")
        } else {
            arrayOf("application/pdf", "image/*", "text/plain", "text/html")
        }
        filePicker.launch(types)
    }

    LaunchedEffect(state.pdfFile, state.photoBitmap, previewPageIdx) {
        renderedPreview = when {
            state.isPhotoMode && state.photoBitmap != null -> state.photoBitmap
            state.pdfFile != null -> withContext(Dispatchers.IO) {
                DocumentProcessor.renderPdfPreviewBitmap(state.pdfFile, previewPageIdx, maxWidthPx = 1440)
            }
            else -> null
        }
    }

    val mediaLabel = when (state.mediaSize) {
        "na_letter_8.5x11in" -> "Letter"
        "na_legal_8.5x14in" -> "Legal"
        "na_index-4x6_4x6in" -> "4 × 6 in"
        "na_5x7_5x7in" -> "5 × 7 in"
        else -> "A4"
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // 1. Top Bar (Circular Back + Centered "Print preview" + Soft Gray "Pick"/"Done" Pill)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                HpCircleIconButton(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    onClick = onBack
                )
                Text(
                    text = "Print preview",
                    style = MaterialTheme.typography.titleMedium
                )
                Surface(
                    shape = RoundedCornerShape(50),
                    color = HpTopCircleBg,
                    modifier = Modifier.clickable {
                        if (renderedPreview == null) launchFilePicker() else onBack()
                    }
                ) {
                    Text(
                        text = if (renderedPreview == null) "Select" else "Done",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFF1C1F2A),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }

            // 2. Center Framed White Paper Sheet Preview (Screenshot 5)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 32.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                if (state.isLoadingFile) {
                    CircularProgressIndicator(color = HpElectricBlue)
                } else if (renderedPreview != null) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .fillMaxHeight(0.90f)
                                .aspectRatio(if (state.landscape) 1.414f else 0.707f)
                                .shadow(6.dp, RoundedCornerShape(3.dp))
                                .background(Color.White, RoundedCornerShape(3.dp))
                                .clickable { launchFilePicker() }
                                .padding(if (state.isPhotoMode && state.photoFillCrop) 0.dp else 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = renderedPreview!!.asImageBitmap(),
                                contentDescription = "Document page preview",
                                contentScale = if (state.isPhotoMode && state.photoFillCrop)
                                    ContentScale.Crop else ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        if (!state.isPhotoMode && state.totalPages > 1) {
                            Spacer(Modifier.height(8.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                TextButton(
                                    onClick = { previewPageIdx = (previewPageIdx - 1).coerceAtLeast(0) },
                                    enabled = previewPageIdx > 0
                                ) { Text("Prev") }
                                Text(
                                    "Page ${previewPageIdx + 1} of ${state.totalPages}",
                                    style = MaterialTheme.typography.labelMedium
                                )
                                TextButton(
                                    onClick = { previewPageIdx = (previewPageIdx + 1).coerceAtMost(state.totalPages - 1) },
                                    enabled = previewPageIdx < state.totalPages - 1
                                ) { Text("Next") }
                            }
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color.White,
                        shadowElevation = 2.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { launchFilePicker() }
                    ) {
                        Column(
                            modifier = Modifier.padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                if (state.isPhotoMode) "Tap to select a photo"
                                else "Tap to select a document",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                if (state.isPhotoMode) "Supports JPEG, PNG & WebP photos"
                                else "Supports PDF, images, plain text & HTML",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = launchFilePicker,
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(containerColor = HpElectricBlue)
                            ) {
                                Text(if (state.isPhotoMode) "Choose photo" else "Choose file")
                            }
                        }
                    }
                }
            }

            // 3. Bottom Rounded White Print Sheet (Exact Screenshot 5 layout)
            Surface(
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                color = Color.White,
                shadowElevation = 10.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    // Drag handle pill
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .width(36.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xFFC8CCD8))
                    )
                    Spacer(Modifier.height(8.dp))

                    // Row 1: Printer
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (printers.isEmpty()) onOpenDiscovery() else showPrinterPicker = true
                            }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Printer",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(0.4f)
                        )
                        Row(
                            modifier = Modifier.weight(0.6f),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (isPrinterOnline && activePrinter != null) HpStatusGreen else Color(0xFF9EA4B5))
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = activePrinter?.modelName ?: "Select printer",
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                Icons.Default.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // Row 2: Copies (- 1 +)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Copies",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { onUpdateConfig { it.copy(copies = (it.copies - 1).coerceAtLeast(1)) } },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Default.Remove, contentDescription = "Decrease", modifier = Modifier.size(18.dp))
                        }
                        Text(
                            text = "${state.copies}",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(horizontal = 10.dp)
                        )
                        IconButton(
                            onClick = { onUpdateConfig { it.copy(copies = (it.copies + 1).coerceAtMost(99)) } },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Increase", modifier = Modifier.size(18.dp))
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // Row 3: Paper Size (Letter / A4 >)
                    Box {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showPaperMenu = true }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Paper Size",
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f)
                            )
                            Text(text = mediaLabel, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                Icons.Default.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        DropdownMenu(
                            expanded = showPaperMenu,
                            onDismissRequest = { showPaperMenu = false }
                        ) {
                            listOf(
                                "iso_a4_210x297mm" to "A4 (210 × 297 mm)",
                                "na_letter_8.5x11in" to "Letter (8.5 × 11 in)",
                                "na_legal_8.5x14in" to "Legal (8.5 × 14 in)",
                                "na_index-4x6_4x6in" to "4 × 6 in Photo",
                                "na_5x7_5x7in" to "5 × 7 in Photo"
                            ).forEach { (id, lbl) ->
                                DropdownMenuItem(
                                    text = { Text(lbl) },
                                    onClick = {
                                        showPaperMenu = false
                                        onUpdateConfig { it.copy(mediaSize = id) }
                                    }
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // Row 4: Color, Quality & More Options
                    val qualityLabel = when (state.quality) {
                        3 -> "Draft"
                        4 -> "Normal"
                        else -> "Best"
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showMoreOptionsDialog = true }
                            .padding(vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Print Options",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = (if (state.color) "Color" else "B&W") +
                                " • $qualityLabel" +
                                (if (state.duplex) " • 2-Sided" else "") +
                                (if (state.landscape) " • Landscape" else ""),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    // Full-width HP Electric Blue "Print" Pill Button (Screenshot 5)
                    Button(
                        onClick = onPrintNow,
                        enabled = !state.isPrinting && (state.pdfFile != null || state.photoBitmap != null),
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = HpElectricBlue,
                            disabledContainerColor = Color(0xFFCBD3FC),
                            contentColor = Color.White,
                            disabledContentColor = Color.White
                        ),
                        contentPadding = PaddingValues(vertical = 13.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (state.isPrinting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Printing...", style = MaterialTheme.typography.labelLarge)
                        } else {
                            Text("Print", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }

    if (showPrinterPicker) {
        AlertDialog(
            onDismissRequest = { showPrinterPicker = false },
            title = { Text("Select printer") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    printers.forEach { p ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectPrinter(p.id)
                                    showPrinterPicker = false
                                }
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text(p.nickname, style = MaterialTheme.typography.titleSmall)
                                Text("${p.modelName} • ${p.ipAddress}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    showPrinterPicker = false
                    onOpenDiscovery()
                }) { Text("Connect new printer") }
            },
            dismissButton = {
                TextButton(onClick = { showPrinterPicker = false }) { Text("Close") }
            }
        )
    }

    if (showMoreOptionsDialog) {
        AlertDialog(
            onDismissRequest = { showMoreOptionsDialog = false },
            title = { Text("More print options") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Print quality", style = MaterialTheme.typography.bodySmall)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(3 to "Draft", 4 to "Normal", 5 to "Best").forEach { (q, lbl) ->
                            FilterChip(
                                selected = state.quality == q,
                                onClick = { onUpdateConfig { it.copy(quality = q) } },
                                label = { Text(lbl) }
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Color printing", modifier = Modifier.weight(1f))
                        HpSwitch(
                            checked = state.color,
                            onCheckedChange = { v -> onUpdateConfig { it.copy(color = v) } }
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Landscape orientation", modifier = Modifier.weight(1f))
                        HpSwitch(
                            checked = state.landscape,
                            onCheckedChange = { v -> onUpdateConfig { it.copy(landscape = v) } }
                        )
                    }
                    if (state.isPhotoMode) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Fill page (crop borders)", modifier = Modifier.weight(1f))
                            HpSwitch(
                                checked = state.photoFillCrop,
                                onCheckedChange = { v -> onUpdateConfig { it.copy(photoFillCrop = v) } }
                            )
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Two-sided (Duplex)", modifier = Modifier.weight(1f))
                            HpSwitch(
                                checked = state.duplex,
                                onCheckedChange = { v -> onUpdateConfig { it.copy(duplex = v) } }
                            )
                        }
                        if (state.totalPages > 1) {
                            OutlinedTextField(
                                value = state.pageRangeInput,
                                onValueChange = { v -> onUpdateConfig { it.copy(pageRangeInput = v) } },
                                label = { Text("Page range (blank = all, e.g. 1-3, 5)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            HpCheckbox(
                                checked = state.saveAsPrinterDefault,
                                onCheckedChange = { v -> onUpdateConfig { it.copy(saveAsPrinterDefault = v) } }
                            )
                            Text("Save as default for this printer", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showMoreOptionsDialog = false }) { Text("Done") }
            }
        )
    }
}

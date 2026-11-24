package com.myprinter.app.ui.screens

import android.graphics.Bitmap
import android.graphics.RectF
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowBackIosNew
import androidx.compose.material.icons.filled.ArrowForwardIos
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Scanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.myprinter.app.data.SavedPrinterEntity
import com.myprinter.app.network.ScanColorMode
import com.myprinter.app.network.ScanPaperSize
import com.myprinter.app.network.ScanSource
import com.myprinter.app.pdf.DocumentProcessor
import com.myprinter.app.pdf.ScanFilter
import com.myprinter.app.viewmodel.ScanStudioUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanStudioScreen(
    activePrinter: SavedPrinterEntity?,
    hasAdf: Boolean,
    state: ScanStudioUiState,
    onUpdateState: ((ScanStudioUiState) -> ScanStudioUiState) -> Unit,
    onScanFromPrinter: () -> Unit,
    onOpenCamera: () -> Unit,
    onImportImages: (List<Uri>) -> Unit,
    onRotatePage: () -> Unit,
    onFilterSelected: (ScanFilter) -> Unit,
    onCropChanged: (RectF) -> Unit,
    onMovePage: (Int) -> Unit,
    onDeletePage: () -> Unit,
    onSavePdf: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var showCropDialog by remember { mutableStateOf(false) }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) onImportImages(uris)
    }

    val currentPage = state.pages.getOrNull(state.selectedPageIndex)
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(currentPage) {
        previewBitmap = if (currentPage != null) {
            withContext(Dispatchers.IO) {
                DocumentProcessor.loadProcessedPageBitmap(currentPage, maxDimension = 960)
            }
        } else null
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when {
                            state.autoPrintCopyMode -> "Copy Document"
                            state.idCardTwoSidedMode -> "2-Sided ID Card Scan"
                            else -> "Scan to PDF Studio"
                        }
                    )
                },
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
            // 1. Scanner Hardware Settings Card
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (activePrinter != null)
                                "Scanner: ${activePrinter.nickname} (${activePrinter.ipAddress})"
                            else "No LAN Printer Selected — Camera & Gallery Scan Ready",
                            fontWeight = FontWeight.Bold
                        )

                        // Source + Color Chips
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = state.source == ScanSource.PLATEN,
                                onClick = { onUpdateState { it.copy(source = ScanSource.PLATEN) } },
                                label = { Text("Flatbed Glass") }
                            )
                            if (hasAdf) {
                                FilterChip(
                                    selected = state.source == ScanSource.ADF,
                                    onClick = { onUpdateState { it.copy(source = ScanSource.ADF) } },
                                    label = { Text("ADF Feeder") }
                                )
                            }
                            ScanColorMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = state.colorMode == mode,
                                    onClick = { onUpdateState { it.copy(colorMode = mode) } },
                                    label = { Text(mode.label) }
                                )
                            }
                        }

                        // DPI + Paper Size Chips
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(150, 200, 300, 600).forEach { dpiVal ->
                                FilterChip(
                                    selected = state.dpi == dpiVal,
                                    onClick = { onUpdateState { it.copy(dpi = dpiVal) } },
                                    label = { Text(if (dpiVal == 150) "150 DPI (Fast)" else "$dpiVal DPI") }
                                )
                            }
                            listOf(ScanPaperSize.A4, ScanPaperSize.LETTER, ScanPaperSize.PHOTO_4X6).forEach { ps ->
                                FilterChip(
                                    selected = state.paperSize == ps,
                                    onClick = { onUpdateState { it.copy(paperSize = ps) } },
                                    label = { Text(ps.name) }
                                )
                            }
                        }

                        // Capture Action Buttons
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onScanFromPrinter,
                                enabled = !state.isScanningPage && !state.isBuildingPdf,
                                modifier = Modifier.weight(1.3f)
                            ) {
                                if (state.isScanningPage) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Scanning...")
                                } else {
                                    Icon(Icons.Default.Scanner, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (state.pages.isEmpty()) "Scan Page" else "Scan Next")
                                }
                            }
                            OutlinedButton(
                                onClick = onOpenCamera,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Camera")
                            }
                            OutlinedButton(
                                onClick = { galleryLauncher.launch("image/*") },
                                modifier = Modifier.weight(0.9f)
                            ) {
                                Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Add")
                            }
                        }
                    }
                }
            }

            // 2. Preview & Page Studio Editor
            if (currentPage != null && previewBitmap != null) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                "Page ${state.selectedPageIndex + 1} of ${state.pages.size}",
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.height(8.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(310.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    bitmap = previewBitmap!!.asImageBitmap(),
                                    contentDescription = "Scanned page preview",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(8.dp)
                                )
                            }

                            Spacer(Modifier.height(10.dp))

                            // Page Tools: Rotate, Crop, Reorder, Delete
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                IconButton(onClick = { onMovePage(-1) }, enabled = state.selectedPageIndex > 0) {
                                    Icon(Icons.Default.ArrowBackIosNew, contentDescription = "Move Earlier")
                                }
                                IconButton(onClick = onRotatePage) {
                                    Icon(Icons.Default.RotateRight, contentDescription = "Rotate 90°")
                                }
                                IconButton(onClick = { showCropDialog = true }) {
                                    Icon(Icons.Default.Crop, contentDescription = "Crop Margins")
                                }
                                IconButton(onClick = onDeletePage) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete Page", tint = MaterialTheme.colorScheme.error)
                                }
                                IconButton(
                                    onClick = { onMovePage(1) },
                                    enabled = state.selectedPageIndex < state.pages.lastIndex
                                ) {
                                    Icon(Icons.Default.ArrowForwardIos, contentDescription = "Move Later")
                                }
                            }

                            // Filter Strip
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ScanFilter.entries.forEach { f ->
                                    FilterChip(
                                        selected = currentPage.filter == f,
                                        onClick = { onFilterSelected(f) },
                                        label = { Text(f.label) }
                                    )
                                }
                            }

                            // Page Selector Strip when multi-page
                            if (state.pages.size > 1) {
                                Spacer(Modifier.height(8.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    itemsIndexed(state.pages) { index, _ ->
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(
                                                    if (index == state.selectedPageIndex)
                                                        MaterialTheme.colorScheme.primary
                                                    else MaterialTheme.colorScheme.surfaceVariant
                                                )
                                                .clickable { onUpdateState { it.copy(selectedPageIndex = index) } }
                                                .padding(horizontal = 14.dp, vertical = 8.dp)
                                        ) {
                                            Text(
                                                "P${index + 1}",
                                                color = if (index == state.selectedPageIndex)
                                                    MaterialTheme.colorScheme.onPrimary
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. PDF Output & OCR Options Card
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
                        OutlinedTextField(
                            value = state.documentTitle,
                            onValueChange = { title -> onUpdateState { it.copy(documentTitle = title) } },
                            label = { Text("PDF Document Filename") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Searchable PDF (Offline OCR)", fontWeight = FontWeight.Medium)
                                Text(
                                    "Embeds selectable text layer on-device with ML Kit",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = state.enableOcr,
                                onCheckedChange = { v -> onUpdateState { it.copy(enableOcr = v) } }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("2-Sided ID Card on 1 Page", fontWeight = FontWeight.Medium)
                                Text(
                                    "Merges pairs of front & back scans onto 1 A4 page",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = state.idCardTwoSidedMode,
                                onCheckedChange = { v -> onUpdateState { it.copy(idCardTwoSidedMode = v) } }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Open Share Sheet after saving PDF", modifier = Modifier.weight(1f))
                            Switch(
                                checked = state.autoShareAfterSave,
                                onCheckedChange = { v -> onUpdateState { it.copy(autoShareAfterSave = v) } }
                            )
                        }

                        Button(
                            onClick = onSavePdf,
                            enabled = state.pages.isNotEmpty() && !state.isBuildingPdf,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            if (state.isBuildingPdf) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Generating Searchable PDF...")
                            } else {
                                Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (state.autoPrintCopyMode)
                                        "Create PDF & Print Copy (${state.pages.size} pg)"
                                    else "Create & Save PDF (${state.pages.size} pg)"
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCropDialog && currentPage != null) {
        var left by remember(currentPage) { mutableFloatStateOf(currentPage.cropNormalized.left) }
        var top by remember(currentPage) { mutableFloatStateOf(currentPage.cropNormalized.top) }
        var right by remember(currentPage) { mutableFloatStateOf(currentPage.cropNormalized.right) }
        var bottom by remember(currentPage) { mutableFloatStateOf(currentPage.cropNormalized.bottom) }

        AlertDialog(
            onDismissRequest = { showCropDialog = false },
            title = { Text("Adjust Page Crop Margins") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { left = 0f; top = 0f; right = 1f; bottom = 1f }) {
                            Text("Full Page")
                        }
                        OutlinedButton(onClick = { left = 0.05f; top = 0.05f; right = 0.95f; bottom = 0.95f }) {
                            Text("Trim Borders")
                        }
                    }
                    Text("Left Margin: ${(left * 100).toInt()}%")
                    Slider(value = left, onValueChange = { left = it.coerceAtMost(right - 0.1f) }, valueRange = 0f..0.8f)
                    Text("Top Margin: ${(top * 100).toInt()}%")
                    Slider(value = top, onValueChange = { top = it.coerceAtMost(bottom - 0.1f) }, valueRange = 0f..0.8f)
                    Text("Right Edge: ${(right * 100).toInt()}%")
                    Slider(value = right, onValueChange = { right = it.coerceAtLeast(left + 0.1f) }, valueRange = 0.2f..1f)
                    Text("Bottom Edge: ${(bottom * 100).toInt()}%")
                    Slider(value = bottom, onValueChange = { bottom = it.coerceAtLeast(top + 0.1f) }, valueRange = 0.2f..1f)
                }
            },
            confirmButton = {
                Button(onClick = {
                    onCropChanged(RectF(left, top, right, bottom))
                    showCropDialog = false
                }) { Text("Apply Crop") }
            },
            dismissButton = {
                TextButton(onClick = { showCropDialog = false }) { Text("Cancel") }
            }
        )
    }
}

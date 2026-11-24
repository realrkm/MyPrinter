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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material.icons.filled.Scanner
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.myprinter.app.data.SavedPrinterEntity
import com.myprinter.app.network.ScanColorMode
import com.myprinter.app.network.ScanPaperSize
import com.myprinter.app.network.ScanSource
import com.myprinter.app.pdf.DocumentProcessor
import com.myprinter.app.pdf.ScanFilter
import com.myprinter.app.ui.components.HpCircleIconButton
import com.myprinter.app.ui.components.HpDockCircleButton
import com.myprinter.app.ui.theme.HpElectricBlue
import com.myprinter.app.viewmodel.ScanStudioUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Matches HP's "Scan preview" screen (Screenshot 4):
 * - Top circular Back button + centered "Scan preview"
 * - Outlined "+ Add" and "Rotate" pills
 * - Large center preview with overlapping blue "..." circle & bottom-right page/layer badge
 * - Bottom white action dock with circular outlined Print, Share/Save, and Shortcuts buttons
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanStudioScreen(
    activePrinter: SavedPrinterEntity?,
    hasAdf: Boolean,
    state: ScanStudioUiState,
    onUpdateState: ((ScanStudioUiState) -> ScanStudioUiState) -> Unit,
    onScanFromPrinter: () -> Unit,
    onCancelScan: () -> Unit,
    onOpenCamera: () -> Unit,
    onImportImages: (List<Uri>) -> Unit,
    onRotatePage: () -> Unit,
    onFilterSelected: (ScanFilter) -> Unit,
    onCropChanged: (RectF) -> Unit,
    onMovePage: (Int) -> Unit,
    onDeletePage: () -> Unit,
    onSavePdf: () -> Unit,
    onPrintPdf: () -> Unit,
    onOpenShortcuts: () -> Unit,
    onBack: () -> Unit
) {
    var showAddMenu by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showCropDialog by remember { mutableStateOf(false) }
    var showSaveShareDialog by remember { mutableStateOf(false) }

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
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            // Exact white bottom dock from Screenshot 4 (only current MyPrinter features: Print, Share/Save, Shortcuts)
            Surface(
                color = Color.White,
                shadowElevation = 6.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 14.dp, horizontal = 24.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HpDockActionColumn(
                        icon = Icons.Default.Print,
                        label = "Print",
                        enabled = state.pages.isNotEmpty() && !state.isBuildingPdf,
                        onClick = onPrintPdf
                    )
                    HpDockActionColumn(
                        icon = Icons.Default.IosShare,
                        label = if (state.isBuildingPdf) "Saving..." else "Share/Save",
                        enabled = state.pages.isNotEmpty() && !state.isBuildingPdf,
                        onClick = { showSaveShareDialog = true }
                    )
                    HpDockActionColumn(
                        icon = Icons.Default.ElectricBolt,
                        label = "Shortcuts",
                        enabled = true,
                        onClick = onOpenShortcuts
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 18.dp, vertical = 10.dp)
        ) {
            // 1. Top Bar: Circular Back + Centered "Scan preview"
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
            ) {
                HpCircleIconButton(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    onClick = onBack,
                    modifier = Modifier.align(Alignment.CenterStart)
                )
                Text(
                    text = "Scan preview",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            Spacer(Modifier.height(12.dp))

            // 2. Outlined Pill Action Row ("+ Add", "Rotate", "Scan settings") matching Screenshot 4
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    HpOutlinedPillButton(
                        icon = Icons.Default.Add,
                        label = if (state.isScanningPage) "Scanning..." else "Add",
                        onClick = { showAddMenu = true }
                    )
                    DropdownMenu(
                        expanded = showAddMenu,
                        onDismissRequest = { showAddMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Scan from printer (${state.dpi} DPI)") },
                            leadingIcon = { Icon(Icons.Default.Scanner, contentDescription = null) },
                            onClick = {
                                showAddMenu = false
                                onScanFromPrinter()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Camera scan") },
                            leadingIcon = { Icon(Icons.Default.CameraAlt, contentDescription = null) },
                            onClick = {
                                showAddMenu = false
                                onOpenCamera()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Import from gallery") },
                            leadingIcon = { Icon(Icons.Default.PhotoLibrary, contentDescription = null) },
                            onClick = {
                                showAddMenu = false
                                galleryLauncher.launch("image/*")
                            }
                        )
                    }
                }

                HpOutlinedPillButton(
                    icon = Icons.Default.Rotate90DegreesCw,
                    label = "Rotate",
                    enabled = currentPage != null,
                    onClick = onRotatePage
                )

                HpOutlinedPillButton(
                    icon = Icons.Default.Tune,
                    label = "${state.dpi} DPI • ${state.colorMode.label}",
                    onClick = { showSettingsSheet = true }
                )
            }

            Spacer(Modifier.height(16.dp))

            // 3. Main Center Document / Image Preview Area
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                if (state.isScanningPage) {
                    val liveFrame = state.liveScanFrame
                    val sheetAspect = liveFrame?.pageAspectRatio
                        ?: (state.paperSize.widthInches / state.paperSize.heightInches).toFloat()
                    val rawProgress = (liveFrame?.progressFraction ?: 0.02f).coerceIn(0.01f, 0.99f)
                    val smoothProgress by androidx.compose.animation.core.animateFloatAsState(
                        targetValue = rawProgress,
                        animationSpec = androidx.compose.animation.core.tween(durationMillis = 95),
                        label = "scanBeamProgress"
                    )

                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        // Live Progressive Paper Stage: continuously reveals scanned top portion
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            LiveProgressivePaperSheet(
                                stripBitmap = liveFrame?.stripBitmap,
                                progressFraction = smoothProgress,
                                aspectRatio = sheetAspect.coerceIn(0.5f, 1.6f)
                            )
                        }

                        Spacer(Modifier.height(10.dp))

                        // Live Status + Cancel Pill below progressive sheet
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color.White,
                            shadowElevation = 2.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = HpElectricBlue
                                )
                                val kbText = liveFrame?.bytesReceived?.takeIf { it > 0 }?.let { " (${it / 1024} KB)" }.orEmpty()
                                Text(
                                    text = (liveFrame?.statusMessage ?: "Warming up scanner (${state.dpi} DPI)...") + kbText,
                                    style = MaterialTheme.typography.labelMedium
                                )
                                OutlinedButton(
                                    onClick = onCancelScan,
                                    shape = RoundedCornerShape(50),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.height(30.dp)
                                ) {
                                    Text("Cancel", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                } else if (currentPage != null && previewBitmap != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            bitmap = previewBitmap!!.asImageBitmap(),
                            contentDescription = "Scanned page",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .shadow(4.dp, RoundedCornerShape(6.dp))
                                .background(Color.White, RoundedCornerShape(6.dp))
                        )

                        // Top-right vivid blue "..." circle button (Screenshot 4)
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 4.dp, y = (-8).dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(HpElectricBlue)
                                    .clickable { showMoreMenu = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.MoreHoriz,
                                    contentDescription = "Page options",
                                    tint = Color.White
                                )
                            }

                            DropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false }
                            ) {
                                ScanFilter.entries.forEach { f ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (currentPage.filter == f) "✓ Filter: ${f.label}"
                                                else "Filter: ${f.label}"
                                            )
                                        },
                                        onClick = {
                                            showMoreMenu = false
                                            onFilterSelected(f)
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Crop page margins") },
                                    onClick = {
                                        showMoreMenu = false
                                        showCropDialog = true
                                    }
                                )
                                if (state.selectedPageIndex > 0) {
                                    DropdownMenuItem(
                                        text = { Text("Move page earlier") },
                                        onClick = {
                                            showMoreMenu = false
                                            onMovePage(-1)
                                        }
                                    )
                                }
                                if (state.selectedPageIndex < state.pages.lastIndex) {
                                    DropdownMenuItem(
                                        text = { Text("Move page later") },
                                        onClick = {
                                            showMoreMenu = false
                                            onMovePage(1)
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("PDF & OCR options") },
                                    onClick = {
                                        showMoreMenu = false
                                        showSettingsSheet = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Delete this page", color = MaterialTheme.colorScheme.error) },
                                    onClick = {
                                        showMoreMenu = false
                                        onDeletePage()
                                    }
                                )
                            }
                        }

                        // Bottom-right white circle page/multi-layer button (Screenshot 4)
                        Surface(
                            shape = CircleShape,
                            color = Color.White,
                            shadowElevation = 4.dp,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(12.dp)
                                .size(40.dp)
                                .clickable { showCropDialog = true }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (state.pages.size > 1) {
                                    Text(
                                        "${state.selectedPageIndex + 1}/${state.pages.size}",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                } else {
                                    Icon(
                                        Icons.Default.ContentCopy,
                                        contentDescription = "Pages",
                                        modifier = Modifier.size(18.dp),
                                        tint = Color(0xFF222634)
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // Empty state before first scan
                    Card(
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = activePrinter?.let { "Ready to scan from ${it.nickname}" }
                                    ?: "Scan with Camera or Wi-Fi Printer",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "${state.source.label} • ${state.colorMode.label} • ${state.dpi} DPI",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = onScanFromPrinter,
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(containerColor = HpElectricBlue),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Scanner, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Scan from printer")
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onOpenCamera,
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Camera")
                                }
                                OutlinedButton(
                                    onClick = { galleryLauncher.launch("image/*") },
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Import")
                                }
                            }
                        }
                    }
                }
            }

            // Multi-page selector strip when >1 page scanned
            if (state.pages.size > 1) {
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(state.pages) { idx, _ ->
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (idx == state.selectedPageIndex) HpElectricBlue else Color.White,
                            modifier = Modifier.clickable {
                                onUpdateState { it.copy(selectedPageIndex = idx) }
                            }
                        ) {
                            Text(
                                text = "Page ${idx + 1}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (idx == state.selectedPageIndex) Color.White else Color(0xFF222634),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    // Share / Save quick sheet
    if (showSaveShareDialog) {
        AlertDialog(
            onDismissRequest = { showSaveShareDialog = false },
            title = { Text("Save or share PDF") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = state.documentTitle,
                        onValueChange = { t -> onUpdateState { it.copy(documentTitle = t) } },
                        label = { Text("PDF filename") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Searchable PDF (Offline OCR)", modifier = Modifier.weight(1f))
                        Switch(
                            checked = state.enableOcr,
                            onCheckedChange = { v -> onUpdateState { it.copy(enableOcr = v) } }
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("2-Sided ID Card on 1 Page", modifier = Modifier.weight(1f))
                        Switch(
                            checked = state.idCardTwoSidedMode,
                            onCheckedChange = { v -> onUpdateState { it.copy(idCardTwoSidedMode = v) } }
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = HpElectricBlue),
                    onClick = {
                        showSaveShareDialog = false
                        onUpdateState { it.copy(autoShareAfterSave = true) }
                        onSavePdf()
                    }
                ) { Text("Save & Share") }
            },
            dismissButton = {
                OutlinedButton(onClick = {
                    showSaveShareDialog = false
                    onUpdateState { it.copy(autoShareAfterSave = false) }
                    onSavePdf()
                }) { Text("Save PDF") }
            }
        )
    }

    // Scanner hardware & PDF settings bottom sheet
    if (showSettingsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false },
            containerColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Scan & PDF settings", style = MaterialTheme.typography.titleMedium)

                Text("Source & Color", style = MaterialTheme.typography.bodySmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = state.source == ScanSource.PLATEN,
                        onClick = { onUpdateState { it.copy(source = ScanSource.PLATEN) } },
                        label = { Text("Flatbed") }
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

                Text("Resolution & Paper Size", style = MaterialTheme.typography.bodySmall)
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

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Searchable PDF (Offline OCR)", modifier = Modifier.weight(1f))
                    Switch(
                        checked = state.enableOcr,
                        onCheckedChange = { v -> onUpdateState { it.copy(enableOcr = v) } }
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("2-Sided ID Card on 1 Page", modifier = Modifier.weight(1f))
                    Switch(
                        checked = state.idCardTwoSidedMode,
                        onCheckedChange = { v -> onUpdateState { it.copy(idCardTwoSidedMode = v) } }
                    )
                }

                Spacer(Modifier.height(12.dp))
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
            title = { Text("Crop margins") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { left = 0f; top = 0f; right = 1f; bottom = 1f }) { Text("Reset") }
                        OutlinedButton(onClick = { left = 0.05f; top = 0.05f; right = 0.95f; bottom = 0.95f }) { Text("Auto Trim") }
                    }
                    Text("Left: ${(left * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                    Slider(value = left, onValueChange = { left = it.coerceAtMost(right - 0.1f) }, valueRange = 0f..0.8f)
                    Text("Top: ${(top * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                    Slider(value = top, onValueChange = { top = it.coerceAtMost(bottom - 0.1f) }, valueRange = 0f..0.8f)
                    Text("Right: ${(right * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                    Slider(value = right, onValueChange = { right = it.coerceAtLeast(left + 0.1f) }, valueRange = 0.2f..1f)
                    Text("Bottom: ${(bottom * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                    Slider(value = bottom, onValueChange = { bottom = it.coerceAtLeast(top + 0.1f) }, valueRange = 0.2f..1f)
                }
            },
            confirmButton = {
                Button(onClick = {
                    onCropChanged(RectF(left, top, right, bottom))
                    showCropDialog = false
                }) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { showCropDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun HpOutlinedPillButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = Color.White.copy(alpha = if (enabled) 0.92f else 0.5f),
        modifier = Modifier
            .border(1.dp, Color(0xFF7D8294), RoundedCornerShape(50))
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(17.dp),
                tint = if (enabled) Color(0xFF1F2330) else Color(0xFF989EAE)
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (enabled) Color(0xFF1F2330) else Color(0xFF989EAE)
            )
        }
    }
}

@Composable
private fun HpDockActionColumn(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        HpDockCircleButton(
            icon = icon,
            contentDescription = label,
            onClick = onClick,
            enabled = enabled
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = if (enabled) Color(0xFF222634) else Color(0xFFA5ABB8)
        )
    }
}

@Composable
private fun LiveProgressivePaperSheet(
    stripBitmap: Bitmap?,
    progressFraction: Float,
    aspectRatio: Float
) {
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .aspectRatio(aspectRatio, matchHeightConstraintsFirst = true)
            .shadow(6.dp, RoundedCornerShape(8.dp))
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFFF6F7FB))
            .border(1.dp, Color(0xFFDADEEB), RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top scanned portion revealed continuously as scanlines arrive from the flatbed
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(progressFraction.coerceIn(0.01f, 0.99f))
                    .background(Color.White)
            ) {
                if (stripBitmap != null) {
                    Image(
                        bitmap = stripBitmap.asImageBitmap(),
                        contentDescription = "Live scanned document strip",
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // Glowing HP Electric Blue scanner light bar right along the active scan line
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .background(HpElectricBlue)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            listOf(HpElectricBlue.copy(alpha = 0.24f), Color.Transparent)
                        )
                    )
            )
        }
    }
}

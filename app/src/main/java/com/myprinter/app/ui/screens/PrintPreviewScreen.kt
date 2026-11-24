package com.myprinter.app.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.myprinter.app.data.SavedPrinterEntity
import com.myprinter.app.pdf.DocumentProcessor
import com.myprinter.app.viewmodel.PrintStudioUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrintPreviewScreen(
    activePrinter: SavedPrinterEntity?,
    state: PrintStudioUiState,
    onPickUri: (Uri) -> Unit,
    onOpenDiscovery: () -> Unit,
    onUpdateConfig: ((PrintStudioUiState) -> PrintStudioUiState) -> Unit,
    onPrintNow: () -> Unit,
    onBack: () -> Unit
) {
    var previewPageIdx by remember { mutableIntStateOf(0) }
    var renderedPreview by remember { mutableStateOf<Bitmap?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            previewPageIdx = 0
            onPickUri(uri)
        }
    }

    LaunchedEffect(state.pdfFile, state.photoBitmap, previewPageIdx) {
        renderedPreview = when {
            state.isPhotoMode && state.photoBitmap != null -> state.photoBitmap
            state.pdfFile != null -> withContext(Dispatchers.IO) {
                DocumentProcessor.renderPdfPreviewBitmap(state.pdfFile, previewPageIdx)
            }
            else -> null
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (state.isPhotoMode) "Print Photo" else "Print Document") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    OutlinedButton(
                        onClick = {
                            val types = if (state.isPhotoMode) {
                                arrayOf("image/*")
                            } else {
                                arrayOf("application/pdf", "image/*", "text/plain", "text/html")
                            }
                            filePicker.launch(types)
                        },
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pick File")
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
            // Active Printer Card
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Print, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = activePrinter?.nickname ?: "No Wi-Fi Printer Selected",
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = activePrinter?.let { "${it.modelName} • ${it.ipAddress}" }
                                    ?: "Connect a Wi-Fi printer to print",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (activePrinter == null) {
                            Button(onClick = onOpenDiscovery) { Text("Connect") }
                        }
                    }
                }
            }

            // Document / Photo Visual Preview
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
                        if (state.isLoadingFile) {
                            CircularProgressIndicator(modifier = Modifier.padding(40.dp))
                        } else if (renderedPreview != null) {
                            Text(state.documentTitle, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(8.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(290.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    bitmap = renderedPreview!!.asImageBitmap(),
                                    contentDescription = "Print preview",
                                    contentScale = if (state.isPhotoMode && state.photoFillCrop)
                                        ContentScale.Crop else ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(8.dp)
                                )
                            }
                            if (!state.isPhotoMode && state.totalPages > 1) {
                                Spacer(Modifier.height(8.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedButton(
                                        onClick = { previewPageIdx = (previewPageIdx - 1).coerceAtLeast(0) },
                                        enabled = previewPageIdx > 0
                                    ) { Text("Prev") }
                                    Spacer(Modifier.width(12.dp))
                                    Text("Page ${previewPageIdx + 1} / ${state.totalPages}")
                                    Spacer(Modifier.width(12.dp))
                                    OutlinedButton(
                                        onClick = { previewPageIdx = (previewPageIdx + 1).coerceAtMost(state.totalPages - 1) },
                                        enabled = previewPageIdx < state.totalPages - 1
                                    ) { Text("Next") }
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier.padding(vertical = 32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("Select a ${if (state.isPhotoMode) "photo" else "PDF, image, or text document"} to print")
                                Spacer(Modifier.height(10.dp))
                                Button(onClick = {
                                    val types = if (state.isPhotoMode) {
                                        arrayOf("image/*")
                                    } else {
                                        arrayOf("application/pdf", "image/*", "text/plain", "text/html")
                                    }
                                    filePicker.launch(types)
                                }) {
                                    Text(if (state.isPhotoMode) "Choose Photo" else "Choose Document")
                                }
                            }
                        }
                    }
                }
            }

            // Print Settings Card
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Copies
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Copies", fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            IconButton(onClick = {
                                onUpdateConfig { it.copy(copies = (it.copies - 1).coerceAtLeast(1)) }
                            }) { Icon(Icons.Default.Remove, contentDescription = "Decrease") }
                            Text("${state.copies}", fontWeight = FontWeight.Bold)
                            IconButton(onClick = {
                                onUpdateConfig { it.copy(copies = (it.copies + 1).coerceAtMost(99)) }
                            }) { Icon(Icons.Default.Add, contentDescription = "Increase") }
                        }

                        // Color Mode & Paper Size
                        Text("Color & Paper Size", fontWeight = FontWeight.Medium)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = state.color,
                                onClick = { onUpdateConfig { it.copy(color = true) } },
                                label = { Text("Color") }
                            )
                            FilterChip(
                                selected = !state.color,
                                onClick = { onUpdateConfig { it.copy(color = false) } },
                                label = { Text("Black & White") }
                            )
                        }

                        val mediaOptions = listOf(
                            "iso_a4_210x297mm" to "A4",
                            "na_letter_8.5x11in" to "Letter",
                            "na_legal_8.5x14in" to "Legal",
                            "na_index-4x6_4x6in" to "4 × 6 Photo",
                            "na_5x7_5x7in" to "5 × 7 Photo"
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            mediaOptions.forEach { (id, label) ->
                                FilterChip(
                                    selected = state.mediaSize == id,
                                    onClick = { onUpdateConfig { it.copy(mediaSize = id) } },
                                    label = { Text(label) }
                                )
                            }
                        }

                        // Orientation & Quality
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = !state.landscape,
                                onClick = { onUpdateConfig { it.copy(landscape = false) } },
                                label = { Text("Portrait") }
                            )
                            FilterChip(
                                selected = state.landscape,
                                onClick = { onUpdateConfig { it.copy(landscape = true) } },
                                label = { Text("Landscape") }
                            )
                            listOf(3 to "Draft", 4 to "Normal", 5 to "Best Quality").forEach { (q, lbl) ->
                                FilterChip(
                                    selected = state.quality == q,
                                    onClick = { onUpdateConfig { it.copy(quality = q) } },
                                    label = { Text(lbl) }
                                )
                            }
                        }

                        if (state.isPhotoMode) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("Fill Full Paper (Crop Edges)", fontWeight = FontWeight.Medium)
                                    Text(
                                        "Disable to fit entire photo inside page margins",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = state.photoFillCrop,
                                    onCheckedChange = { v -> onUpdateConfig { it.copy(photoFillCrop = v) } }
                                )
                            }
                        } else {
                            if (state.totalPages > 1) {
                                OutlinedTextField(
                                    value = state.pageRangeInput,
                                    onValueChange = { v -> onUpdateConfig { it.copy(pageRangeInput = v) } },
                                    label = { Text("Page Range (blank = All ${state.totalPages} pages, or e.g. 1-3, 5)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Two-Sided Printing (Duplex)", modifier = Modifier.weight(1f))
                                Switch(
                                    checked = state.duplex,
                                    onCheckedChange = { v -> onUpdateConfig { it.copy(duplex = v) } }
                                )
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = state.saveAsPrinterDefault,
                                    onCheckedChange = { v -> onUpdateConfig { it.copy(saveAsPrinterDefault = v) } }
                                )
                                Text("Save these settings as default for this printer")
                            }
                        }

                        Button(
                            onClick = onPrintNow,
                            enabled = !state.isPrinting && (state.pdfFile != null || state.photoBitmap != null),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            if (state.isPrinting) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Sending to Printer over Wi-Fi...")
                            } else {
                                Icon(Icons.Default.Print, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Print Now")
                            }
                        }
                    }
                }
            }
        }
    }
}

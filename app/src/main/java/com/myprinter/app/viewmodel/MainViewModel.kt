package com.myprinter.app.viewmodel

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.myprinter.app.MyPrinterApp
import com.myprinter.app.data.PrintScanJobEntity
import com.myprinter.app.data.SavedPrinterEntity
import com.myprinter.app.data.ScannedDocumentEntity
import com.myprinter.app.data.ShortcutEntity
import com.myprinter.app.network.DiscoveredPrinter
import com.myprinter.app.network.PrintJobRequest
import com.myprinter.app.network.PrinterReportKind
import com.myprinter.app.network.ScanColorMode
import com.myprinter.app.network.ScanOutcome
import com.myprinter.app.network.ScanPaperSize
import com.myprinter.app.network.ScanSettings
import com.myprinter.app.network.ScanSource
import com.myprinter.app.network.WifiDiagnostics
import com.myprinter.app.pdf.DocumentProcessor
import com.myprinter.app.pdf.EditableScanPage
import com.myprinter.app.pdf.ScanFilter
import com.myprinter.app.repository.LivePrinterState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ScanStudioUiState(
    val pages: List<EditableScanPage> = emptyList(),
    val selectedPageIndex: Int = 0,
    val source: ScanSource = ScanSource.PLATEN,
    val colorMode: ScanColorMode = ScanColorMode.COLOR,
    val dpi: Int = 600,
    val paperSize: ScanPaperSize = ScanPaperSize.A4,
    val enableOcr: Boolean = false,
    val idCardTwoSidedMode: Boolean = false,
    val autoPrintCopyMode: Boolean = false,
    val autoShareAfterSave: Boolean = false,
    val documentTitle: String = "Scan_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date()),
    val isScanningPage: Boolean = false,
    val liveScanFrame: com.myprinter.app.pdf.LiveScanFrame? = null,
    val isBuildingPdf: Boolean = false
)

data class PrintStudioUiState(
    val isPhotoMode: Boolean = false,
    val documentTitle: String = "",
    val pdfFile: File? = null,
    val photoBitmap: Bitmap? = null,
    val totalPages: Int = 1,
    val copies: Int = 1,
    val color: Boolean = true,
    val duplex: Boolean = false,
    val landscape: Boolean = false,
    val photoFillCrop: Boolean = false,
    val mediaSize: String = "iso_a4_210x297mm",
    val quality: Int = 5,
    val pageRangeInput: String = "", // empty = all pages, or e.g. "1-3, 5"
    val saveAsPrinterDefault: Boolean = false,
    val isLoadingFile: Boolean = false,
    val isPrinting: Boolean = false
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = (application as MyPrinterApp).repository

    val savedPrinters: StateFlow<List<SavedPrinterEntity>> = repo.savedPrinters
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val scannedDocuments: StateFlow<List<ScannedDocumentEntity>> = repo.scannedDocuments
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recentJobs: StateFlow<List<PrintScanJobEntity>> = repo.recentJobs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val shortcuts: StateFlow<List<ShortcutEntity>> = repo.shortcuts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val discoveredPrinters: StateFlow<List<DiscoveredPrinter>> = repo.discoveryManager.discoveredPrinters
    val isDiscovering: StateFlow<Boolean> = repo.discoveryManager.isScanning
    val livePrinterState: StateFlow<LivePrinterState> = repo.livePrinterState

    private val _scanStudio = MutableStateFlow(ScanStudioUiState())
    val scanStudio: StateFlow<ScanStudioUiState> = _scanStudio.asStateFlow()

    private val _printStudio = MutableStateFlow(PrintStudioUiState())
    val printStudio: StateFlow<PrintStudioUiState> = _printStudio.asStateFlow()

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastEvents = _toastEvents.asSharedFlow()

    private val _isProbingManualIp = MutableStateFlow(false)
    val isProbingManualIp: StateFlow<Boolean> = _isProbingManualIp.asStateFlow()

    private val _overrideEwsUrl = MutableStateFlow<String?>(null)
    val overrideEwsUrl: StateFlow<String?> = _overrideEwsUrl.asStateFlow()

    init {
        viewModelScope.launch {
            savedPrinters.collect { list ->
                val active = list.firstOrNull { it.isDefault } ?: list.firstOrNull()
                if (active != null && livePrinterState.value.lastCheckedAt == 0L) {
                    repo.refreshPrinterStatus(active)
                }
            }
        }
    }

    fun activePrinter(): SavedPrinterEntity? {
        val list = savedPrinters.value
        return list.firstOrNull { it.isDefault } ?: list.firstOrNull()
    }

    fun getWifiDiagnostics(): WifiDiagnostics = repo.getWifiDiagnostics()

    fun refreshActivePrinter() {
        val printer = activePrinter() ?: run {
            _toastEvents.tryEmit("Add or select a Wi-Fi printer first")
            return
        }
        viewModelScope.launch {
            repo.refreshPrinterStatus(printer)
        }
    }

    fun startLanDiscovery() {
        repo.discoveryManager.startDiscovery(includeSubnetSweep = true)
    }

    fun stopLanDiscovery() {
        repo.discoveryManager.stopDiscovery()
    }

    fun connectDiscoveredPrinter(printer: DiscoveredPrinter, onConnected: () -> Unit) {
        viewModelScope.launch {
            repo.addOrSelectDiscoveredPrinter(printer)
            _toastEvents.tryEmit("Connected to ${printer.modelName}")
            onConnected()
        }
    }

    fun connectManualIp(ipInput: String, customNickname: String?, onConnected: () -> Unit) {
        if (ipInput.isBlank()) {
            _toastEvents.tryEmit("Please enter the printer's Wi-Fi IP address")
            return
        }
        viewModelScope.launch {
            _isProbingManualIp.value = true
            val found = repo.discoveryManager.probeHost(ipInput)
            _isProbingManualIp.value = false
            if (found != null) {
                repo.addOrSelectDiscoveredPrinter(found, customNickname)
                _toastEvents.tryEmit("Connected to ${found.modelName} (${found.ipAddress})")
                onConnected()
            } else {
                _toastEvents.tryEmit("No Wi-Fi printer responded at $ipInput. Check Wi-Fi connection and IP.")
            }
        }
    }

    fun selectSavedPrinter(id: Long) {
        viewModelScope.launch {
            repo.selectActivePrinter(id)
        }
    }

    fun updatePrinterNickname(printer: SavedPrinterEntity, newNickname: String) {
        if (newNickname.isBlank()) return
        viewModelScope.launch {
            repo.updatePrinterSettings(printer.copy(nickname = newNickname.trim()))
            _toastEvents.tryEmit("Printer nickname saved")
        }
    }

    fun savePrinterSettings(updated: SavedPrinterEntity) {
        viewModelScope.launch {
            repo.updatePrinterSettings(updated)
            repo.refreshPrinterStatus(updated)
            _toastEvents.tryEmit("Saved default settings for ${updated.nickname}")
        }
    }

    fun prepareEwsNavigation(customUrl: String? = null): Boolean {
        val printer = activePrinter()
        if (printer == null && customUrl.isNullOrBlank()) {
            _toastEvents.tryEmit("Connect a Wi-Fi printer first to open its EWS console")
            return false
        }
        _overrideEwsUrl.value = customUrl?.takeIf { it.isNotBlank() }
        return true
    }

    fun clearEwsOverride() {
        _overrideEwsUrl.value = null
    }

    fun removePrinter(printer: SavedPrinterEntity) {
        viewModelScope.launch {
            repo.removePrinter(printer)
            _toastEvents.tryEmit("Removed ${printer.nickname}")
        }
    }

    // --- Scan Studio Actions ---

    fun resetScanStudio(
        copyMode: Boolean = false,
        idCardMode: Boolean = false,
        autoShare: Boolean = false,
        presetColor: ScanColorMode? = null,
        presetDpi: Int? = null,
        enableOcr: Boolean = false
    ) {
        val p = activePrinter()
        val defColor = presetColor ?: runCatching {
            ScanColorMode.valueOf(p?.defaultScanColor ?: "COLOR")
        }.getOrDefault(ScanColorMode.COLOR)
        val defDpi = presetDpi ?: (p?.defaultScanDpi ?: 600)

        _scanStudio.value = ScanStudioUiState(
            colorMode = defColor,
            dpi = defDpi,
            paperSize = ScanPaperSize.A4,
            enableOcr = enableOcr,
            idCardTwoSidedMode = idCardMode,
            autoPrintCopyMode = copyMode,
            autoShareAfterSave = autoShare,
            documentTitle = (if (idCardMode) "IDCard_" else if (copyMode) "Copy_" else "Scan_") +
                SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        )
    }

    fun updateScanStudioConfig(transform: (ScanStudioUiState) -> ScanStudioUiState) {
        _scanStudio.update(transform)
    }

    fun triggerPrinterScanPage() {
        val printer = activePrinter()
        if (printer == null) {
            _toastEvents.tryEmit("Please connect a Wi-Fi printer first, or use Camera Scan")
            return
        }
        val state = _scanStudio.value
        if (state.isScanningPage) return

        viewModelScope.launch {
            _scanStudio.update { it.copy(isScanningPage = true, liveScanFrame = null) }
            val outcome = repo.scanPageFromPrinter(
                printer = printer,
                settings = ScanSettings(
                    source = state.source,
                    colorMode = state.colorMode,
                    dpi = state.dpi,
                    paperSize = state.paperSize
                ),
                onProgress = { frame ->
                    _scanStudio.update { cur ->
                        if (cur.isScanningPage) cur.copy(liveScanFrame = frame) else cur
                    }
                }
            )
            when (outcome) {
                is ScanOutcome.Success -> {
                    val defaultFilter = if (state.colorMode == ScanColorMode.BLACK_AND_WHITE) {
                        ScanFilter.BW_DOCUMENT
                    } else {
                        ScanFilter.ORIGINAL
                    }
                    val addedPages = outcome.allFiles.map { file ->
                        EditableScanPage(
                            id = file.nameWithoutExtension,
                            rawFilePath = file.absolutePath,
                            filter = defaultFilter
                        )
                    }
                    _scanStudio.update { cur ->
                        val updatedPages = cur.pages + addedPages
                        cur.copy(
                            isScanningPage = false,
                            liveScanFrame = null,
                            pages = updatedPages,
                            selectedPageIndex = updatedPages.lastIndex
                        )
                    }
                    val totalCount = _scanStudio.value.pages.size
                    val msg = if (addedPages.size > 1) {
                        "Scanned ${addedPages.size} pages ($totalCount total)"
                    } else {
                        "Scanned page $totalCount"
                    }
                    _toastEvents.tryEmit(msg)
                }
                is ScanOutcome.Error -> {
                    _scanStudio.update { it.copy(isScanningPage = false, liveScanFrame = null) }
                    _toastEvents.tryEmit(outcome.message)
                }
            }
        }
    }

    fun cancelPrinterScan() {
        repo.cancelActiveScan()
    }

    fun addCapturedBitmapToScanStudio(bitmap: Bitmap) {
        viewModelScope.launch(Dispatchers.IO) {
            val defaultFilter = if (_scanStudio.value.colorMode == ScanColorMode.BLACK_AND_WHITE) {
                ScanFilter.BW_DOCUMENT
            } else {
                ScanFilter.MAGIC_COLOR
            }
            val page = DocumentProcessor.saveTempBitmap(getApplication(), bitmap).copy(filter = defaultFilter)
            _scanStudio.update { cur ->
                val list = cur.pages + page
                cur.copy(pages = list, selectedPageIndex = list.lastIndex)
            }
        }
    }

    fun addGalleryImagesToScanStudio(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val added = mutableListOf<EditableScanPage>()
            for (uri in uris) {
                val bmp = DocumentProcessor.decodeUriBitmap(ctx, uri) ?: continue
                added.add(DocumentProcessor.saveTempBitmap(ctx, bmp))
                bmp.recycle()
            }
            if (added.isNotEmpty()) {
                _scanStudio.update { cur ->
                    val list = cur.pages + added
                    cur.copy(pages = list, selectedPageIndex = list.lastIndex)
                }
            }
        }
    }

    fun rotateSelectedScanPage() {
        _scanStudio.update { cur ->
            val idx = cur.selectedPageIndex
            if (idx !in cur.pages.indices) return@update cur
            val updated = cur.pages.toMutableList()
            val p = updated[idx]
            updated[idx] = p.copy(rotationDegrees = (p.rotationDegrees + 90) % 360)
            cur.copy(pages = updated)
        }
    }

    fun setSelectedScanPageFilter(filter: ScanFilter) {
        _scanStudio.update { cur ->
            val idx = cur.selectedPageIndex
            if (idx !in cur.pages.indices) return@update cur
            val updated = cur.pages.toMutableList()
            updated[idx] = updated[idx].copy(filter = filter)
            cur.copy(pages = updated)
        }
    }

    fun setSelectedScanPageCrop(crop: RectF) {
        _scanStudio.update { cur ->
            val idx = cur.selectedPageIndex
            if (idx !in cur.pages.indices) return@update cur
            val updated = cur.pages.toMutableList()
            updated[idx] = updated[idx].copy(cropNormalized = crop)
            cur.copy(pages = updated)
        }
    }

    fun moveSelectedScanPage(delta: Int) {
        _scanStudio.update { cur ->
            val idx = cur.selectedPageIndex
            val target = idx + delta
            if (idx !in cur.pages.indices || target !in cur.pages.indices) return@update cur
            val updated = cur.pages.toMutableList()
            val item = updated.removeAt(idx)
            updated.add(target, item)
            cur.copy(pages = updated, selectedPageIndex = target)
        }
    }

    fun deleteSelectedScanPage() {
        _scanStudio.update { cur ->
            val idx = cur.selectedPageIndex
            if (idx !in cur.pages.indices) return@update cur
            val updated = cur.pages.toMutableList().also { it.removeAt(idx) }
            cur.copy(
                pages = updated,
                selectedPageIndex = (idx - 1).coerceAtLeast(0)
            )
        }
    }

    fun finalizeScanToPdf(context: Context, onFinished: (ScannedDocumentEntity) -> Unit) {
        val state = _scanStudio.value
        if (state.pages.isEmpty() || state.isBuildingPdf) {
            _toastEvents.tryEmit("Scan or capture at least 1 page first")
            return
        }
        val printer = activePrinter()
        viewModelScope.launch {
            _scanStudio.update { it.copy(isBuildingPdf = true) }
            try {
                val (entity, generated) = repo.saveGeneratedScanPdf(
                    printerName = printer?.nickname ?: "Camera Scanner",
                    title = state.documentTitle,
                    pages = state.pages,
                    enableOcr = state.enableOcr,
                    idCardMode = state.idCardTwoSidedMode
                )
                _scanStudio.update { it.copy(isBuildingPdf = false) }

                if (state.autoPrintCopyMode && printer != null) {
                    _toastEvents.tryEmit("PDF saved — sending copy to ${printer.nickname}...")
                    val printRes = repo.printPdfFile(
                        printer = printer,
                        pdfFile = generated.pdfFile,
                        pageIndices = null,
                        jobRequest = PrintJobRequest(
                            jobName = "Copy_${entity.title}",
                            copies = 1,
                            color = state.colorMode == ScanColorMode.COLOR,
                            mediaSize = printer.defaultPaperSize,
                            quality = printer.defaultPrintQuality,
                            dpi = if (printer.defaultPrintQuality >= 5) 300 else 150
                        ),
                        jobTypeLabel = "COPY"
                    )
                    _toastEvents.tryEmit(printRes.message)
                } else {
                    _toastEvents.tryEmit("Saved ${entity.title}.pdf (${entity.pageCount} page${if (entity.pageCount == 1) "" else "s"})")
                }

                if (state.autoShareAfterSave) {
                    DocumentProcessor.sharePdfFile(context, generated.pdfFile)
                }
                onFinished(entity)
            } catch (e: Exception) {
                _scanStudio.update { it.copy(isBuildingPdf = false) }
                _toastEvents.tryEmit("Failed creating PDF: ${e.localizedMessage}")
            }
        }
    }

    // --- Print Studio Actions ---

    private fun applyActivePrinterDefaultsToPrintStudio(isPhoto: Boolean): PrintStudioUiState {
        val p = activePrinter()
        return PrintStudioUiState(
            isPhotoMode = isPhoto,
            color = p?.defaultColor ?: true,
            duplex = if (isPhoto) false else (p?.defaultDuplex ?: false),
            mediaSize = p?.defaultPaperSize ?: "iso_a4_210x297mm",
            quality = p?.defaultPrintQuality ?: 5
        )
    }

    fun openBlankPrintStudio(isPhotoMode: Boolean) {
        _printStudio.value = applyActivePrinterDefaultsToPrintStudio(isPhoto = isPhotoMode)
    }

    fun preparePrintFromPdfFile(file: File, title: String? = null) {
        val base = applyActivePrinterDefaultsToPrintStudio(isPhoto = false)
        val count = DocumentProcessor.getPdfPageCount(file)
        _printStudio.value = base.copy(
            documentTitle = title ?: file.name,
            pdfFile = file,
            totalPages = count
        )
    }

    fun preparePrintFromUri(uri: Uri, forcePhotoMode: Boolean = false) {
        val ctx = getApplication<Application>()
        val mime = ctx.contentResolver.getType(uri).orEmpty().lowercase()
        val displayName = resolveDisplayName(ctx, uri)
        val isImage = forcePhotoMode || mime.startsWith("image/") ||
            displayName.endsWith(".jpg", true) || displayName.endsWith(".jpeg", true) ||
            displayName.endsWith(".png", true) || displayName.endsWith(".webp", true)

        val base = applyActivePrinterDefaultsToPrintStudio(isPhoto = isImage)
        _printStudio.value = base.copy(documentTitle = displayName, isLoadingFile = true)

        viewModelScope.launch(Dispatchers.IO) {
            try {
                when {
                    isImage -> {
                        val bmp = DocumentProcessor.decodeUriBitmap(ctx, uri, maxDim = 2600)
                        _printStudio.update {
                            it.copy(
                                isLoadingFile = false,
                                isPhotoMode = true,
                                photoBitmap = bmp,
                                totalPages = 1
                            )
                        }
                    }
                    mime == "text/plain" || mime == "text/html" ||
                        displayName.endsWith(".txt", true) || displayName.endsWith(".html", true) -> {
                        val rawText = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                        val pdf = DocumentProcessor.renderTextOrHtmlToPdf(
                            ctx,
                            rawText,
                            isHtml = mime == "text/html" || displayName.endsWith(".html", true),
                            title = displayName
                        )
                        val count = DocumentProcessor.getPdfPageCount(pdf)
                        _printStudio.update {
                            it.copy(isLoadingFile = false, isPhotoMode = false, pdfFile = pdf, totalPages = count)
                        }
                    }
                    else -> {
                        val cached = repo.copyUriToCacheFile(uri, "print_doc_${System.currentTimeMillis()}.pdf")
                        val count = cached?.let { DocumentProcessor.getPdfPageCount(it) } ?: 1
                        _printStudio.update {
                            it.copy(isLoadingFile = false, isPhotoMode = false, pdfFile = cached, totalPages = count)
                        }
                    }
                }
            } catch (e: Exception) {
                _printStudio.update { it.copy(isLoadingFile = false) }
                _toastEvents.tryEmit("Unable to load file: ${e.localizedMessage}")
            }
        }
    }

    fun preparePrintFromSharedText(sharedText: String) {
        val base = applyActivePrinterDefaultsToPrintStudio(isPhoto = false)
        _printStudio.value = base.copy(documentTitle = "Shared Note", isLoadingFile = true)
        viewModelScope.launch(Dispatchers.IO) {
            val pdf = DocumentProcessor.renderTextOrHtmlToPdf(getApplication(), sharedText, isHtml = false, title = "Shared_Note")
            val count = DocumentProcessor.getPdfPageCount(pdf)
            _printStudio.update {
                it.copy(isLoadingFile = false, pdfFile = pdf, totalPages = count)
            }
        }
    }

    fun updatePrintStudioConfig(transform: (PrintStudioUiState) -> PrintStudioUiState) {
        _printStudio.update(transform)
    }

    fun executePrintJob(onCompleted: () -> Unit) {
        val printer = activePrinter()
        if (printer == null) {
            _toastEvents.tryEmit("Select or connect a Wi-Fi printer first")
            return
        }
        val state = _printStudio.value
        if (state.isPrinting) return

        viewModelScope.launch {
            _printStudio.update { it.copy(isPrinting = true) }

            if (state.saveAsPrinterDefault && !state.isPhotoMode) {
                repo.updatePrinterSettings(
                    printer.copy(
                        defaultPaperSize = state.mediaSize,
                        defaultColor = state.color,
                        defaultDuplex = state.duplex,
                        defaultPrintQuality = state.quality
                    )
                )
            }

            val req = PrintJobRequest(
                jobName = state.documentTitle.ifBlank { "MyPrinter Document" },
                copies = state.copies,
                color = state.color,
                duplex = state.duplex,
                mediaSize = state.mediaSize,
                quality = state.quality,
                dpi = if (state.quality >= 5) 300 else 150,
                landscape = state.landscape
            )

            val res = if (state.isPhotoMode && state.photoBitmap != null) {
                repo.printPhotoBitmap(printer, state.photoBitmap, state.photoFillCrop, req)
            } else if (state.pdfFile != null) {
                val indices = parsePageRange(state.pageRangeInput, state.totalPages)
                repo.printPdfFile(printer, state.pdfFile, indices, req)
            } else {
                _printStudio.update { it.copy(isPrinting = false) }
                _toastEvents.tryEmit("No document or photo loaded to print")
                return@launch
            }

            _printStudio.update { it.copy(isPrinting = false) }
            _toastEvents.tryEmit(res.message)
            if (res.success) {
                onCompleted()
            }
        }
    }

    fun printDiagnosticTestPage() {
        val printer = activePrinter()
        if (printer == null) {
            _toastEvents.tryEmit("Connect a Wi-Fi printer first to print a diagnostic page")
            return
        }
        viewModelScope.launch {
            _toastEvents.tryEmit("Generating & sending Print Quality Test Page...")
            val pdf = withContext(Dispatchers.IO) {
                DocumentProcessor.createDiagnosticTestPagePdf(
                    getApplication(),
                    "${printer.nickname} (${printer.modelName})",
                    printer.ipAddress
                )
            }
            val res = repo.printPdfFile(
                printer = printer,
                pdfFile = pdf,
                pageIndices = null,
                jobRequest = PrintJobRequest(
                    jobName = "Diagnostic Test Page",
                    copies = 1,
                    color = true,
                    duplex = false,
                    mediaSize = printer.defaultPaperSize,
                    quality = 5,
                    dpi = 300
                ),
                jobTypeLabel = "DIAGNOSTIC"
            )
            _toastEvents.tryEmit(res.message)
        }
    }

    private val _activePrintingReport = MutableStateFlow<PrinterReportKind?>(null)
    val activePrintingReport: StateFlow<PrinterReportKind?> = _activePrintingReport.asStateFlow()

    private val _isCancelingPoolJob = MutableStateFlow(false)
    val isCancelingPoolJob: StateFlow<Boolean> = _isCancelingPoolJob.asStateFlow()

    fun printPrinterReport(reportKind: PrinterReportKind) {
        val printer = activePrinter()
        if (printer == null) {
            _toastEvents.tryEmit("Connect a Wi-Fi printer first")
            return
        }
        if (_activePrintingReport.value != null) return
        viewModelScope.launch {
            _activePrintingReport.value = reportKind
            _toastEvents.tryEmit("Sending ${reportKind.title} to ${printer.nickname}...")
            val res = repo.printPrinterReport(printer, reportKind)
            _activePrintingReport.value = null
            _toastEvents.tryEmit(res.message)
        }
    }

    fun cancelSinglePoolJob(poolJob: com.myprinter.app.repository.PrinterPoolJob) {
        val printer = activePrinter() ?: return
        if (_isCancelingPoolJob.value) return
        viewModelScope.launch {
            _isCancelingPoolJob.value = true
            val ok = repo.cancelPrinterPoolJob(printer, poolJob)
            _isCancelingPoolJob.value = false
            _toastEvents.tryEmit(
                if (ok) "Canceled ${poolJob.title}"
                else "Cancel request sent — refreshing printer pool"
            )
        }
    }

    fun cancelAllActivePrintJobs() {
        val printer = activePrinter() ?: return
        if (_isCancelingPoolJob.value) return
        viewModelScope.launch {
            _isCancelingPoolJob.value = true
            val count = repo.cancelAllPrinterPoolJobs(printer)
            _isCancelingPoolJob.value = false
            _toastEvents.tryEmit(
                if (count > 0) "Canceled $count active job${if (count == 1) "" else "s"} in printer pool"
                else "No active print jobs remained in printer pool"
            )
        }
    }

    // --- Scanned Documents, Shortcuts & Jobs ---

    fun exportDocumentToDownloads(doc: ScannedDocumentEntity) {
        viewModelScope.launch {
            val savedPath = DocumentProcessor.exportPdfToDownloads(getApplication(), File(doc.filePath))
            if (savedPath != null) {
                _toastEvents.tryEmit("Exported to $savedPath")
            } else {
                _toastEvents.tryEmit("Could not save to Downloads")
            }
        }
    }

    fun deleteDocument(doc: ScannedDocumentEntity) {
        viewModelScope.launch {
            repo.deleteScannedDocument(doc)
            _toastEvents.tryEmit("Deleted ${doc.title}.pdf")
        }
    }

    fun addCustomShortcut(title: String, colorMode: String, dpi: Int, autoShare: Boolean, autoPrint: Boolean, ocr: Boolean) {
        viewModelScope.launch {
            repo.saveCustomShortcut(
                ShortcutEntity(
                    title = title.trim().ifBlank { "Custom Scan" },
                    subtitle = "${colorMode.lowercase().replaceFirstChar { it.uppercase() }} • $dpi DPI" +
                        (if (autoShare) " • Auto-Share" else "") +
                        (if (autoPrint) " • Auto-Print" else ""),
                    actionType = "CUSTOM_SCAN",
                    scanColorMode = colorMode,
                    scanDpi = dpi,
                    autoShare = autoShare,
                    autoPrint = autoPrint,
                    enableOcr = ocr,
                    sortOrder = 50
                )
            )
            _toastEvents.tryEmit("Shortcut created")
        }
    }

    fun removeShortcut(shortcut: ShortcutEntity) {
        viewModelScope.launch {
            repo.deleteShortcut(shortcut)
        }
    }

    fun clearCompletedJobs() {
        viewModelScope.launch {
            repo.clearJobHistory()
        }
    }

    private fun parsePageRange(input: String, maxPages: Int): List<Int>? {
        val clean = input.trim()
        if (clean.isEmpty()) return null
        val result = sortedSetOf<Int>()
        for (part in clean.split(',')) {
            val token = part.trim()
            if (token.contains('-')) {
                val start = token.substringBefore('-').trim().toIntOrNull() ?: continue
                val end = token.substringAfter('-').trim().toIntOrNull() ?: continue
                for (p in minOf(start, end)..maxOf(start, end)) {
                    if (p in 1..maxPages) result.add(p - 1)
                }
            } else {
                val p = token.toIntOrNull() ?: continue
                if (p in 1..maxPages) result.add(p - 1)
            }
        }
        return result.toList().takeIf { it.isNotEmpty() }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Document"
        } catch (_: Exception) {
            "Document"
        }
    }
}

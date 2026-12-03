package com.myprinter.app.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import com.myprinter.app.data.AppDatabase
import com.myprinter.app.data.PrintScanJobEntity
import com.myprinter.app.data.SavedPrinterEntity
import com.myprinter.app.data.ScannedDocumentEntity
import com.myprinter.app.data.ShortcutEntity
import com.myprinter.app.network.DiscoveredPrinter
import com.myprinter.app.network.EsclScannerClient
import com.myprinter.app.network.HpDeviceDetails
import com.myprinter.app.network.HpLedmClient
import com.myprinter.app.network.IppClient
import com.myprinter.app.network.PrintJobRequest
import com.myprinter.app.network.PrintResult
import com.myprinter.app.network.PrinterDiscoveryManager
import com.myprinter.app.network.PrinterReportKind
import com.myprinter.app.network.ScanOutcome
import com.myprinter.app.network.ScanSettings
import com.myprinter.app.network.ScannerCapabilities
import com.myprinter.app.network.SupplyCartridge
import com.myprinter.app.network.WifiDiagnostics
import com.myprinter.app.network.WifiNetworkHelper
import com.myprinter.app.pdf.DocumentProcessor
import com.myprinter.app.pdf.EditableScanPage
import com.myprinter.app.pdf.GeneratedPdfResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

data class PrinterPoolJob(
    val uid: String,
    val title: String,
    val subtitle: String,
    val stateLabel: String,
    val isActive: Boolean,
    val ippJobId: Int? = null,
    val ippUser: String = "MyPrinter",
    val hpJobUrl: String? = null,
    val isInFlightTransfer: Boolean = false
)

data class LivePrinterState(
    val isChecking: Boolean = false,
    val isOnline: Boolean = false,
    val statusText: String = "Not connected",
    val detailedStatusText: String = "Offline",
    val supplies: List<SupplyCartridge> = emptyList(),
    val supportsColor: Boolean = true,
    val supportsDuplex: Boolean = false,
    val supportedFormats: List<String> = emptyList(),
    val scannerCapabilities: ScannerCapabilities? = null,
    val hpDetails: HpDeviceDetails? = null,
    val activePoolJobs: List<PrinterPoolJob> = emptyList(),
    val ewsUrl: String? = null,
    val lastCheckedAt: Long = 0L
)

class PrinterRepository(private val context: Context) {

    private val db = AppDatabase.getInstance(context)
    private val printerDao = db.printerDao()
    private val docDao = db.scannedDocumentDao()
    private val jobDao = db.jobDao()
    private val shortcutDao = db.shortcutDao()

    val discoveryManager = PrinterDiscoveryManager(context)
    private val ippClient = IppClient(context)
    private val esclClient = EsclScannerClient(context)
    private val hpClient = HpLedmClient(context)

    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var inFlightJobTitle: String? = null

    private val _liveState = MutableStateFlow(LivePrinterState())
    val livePrinterState: StateFlow<LivePrinterState> = _liveState.asStateFlow()

    val savedPrinters: Flow<List<SavedPrinterEntity>> = printerDao.observeAllPrinters()
    val scannedDocuments: Flow<List<ScannedDocumentEntity>> = docDao.observeAllDocuments()
    val recentJobs: Flow<List<PrintScanJobEntity>> = jobDao.observeRecentJobs()
    val shortcuts: Flow<List<ShortcutEntity>> = shortcutDao.observeShortcuts()

    init {
        repoScope.launch {
            if (shortcutDao.countShortcuts() == 0) {
                shortcutDao.insertShortcuts(AppDatabase.defaultShortcuts())
            }
            discoveryManager.discoveredPrinters.collect { discoveredList ->
                autoRecoverChangedIps(discoveredList)
            }
        }
    }

    fun getWifiDiagnostics(): WifiDiagnostics = WifiNetworkHelper.getDiagnostics(context)

    private suspend fun autoRecoverChangedIps(discoveredList: List<DiscoveredPrinter>) {
        if (discoveredList.isEmpty()) return
        val saved = printerDao.getAllPrinters()
        for (sp in saved) {
            val match = discoveredList.firstOrNull { d ->
                (sp.uuid.isNotBlank() && d.uuid.equals(sp.uuid, ignoreCase = true)) ||
                    (sp.serialNumber.isNotBlank() && d.serialNumber.equals(sp.serialNumber, ignoreCase = true)) ||
                    (sp.discoveryName.isNotBlank() && d.discoveryName.equals(sp.discoveryName, ignoreCase = true))
            }
            if (match != null && match.ipAddress != sp.ipAddress) {
                val updatedEws = WifiNetworkHelper.normalizePrinterEwsUrl(
                    rawUrl = sp.ewsUrl.ifBlank { match.ewsUrl },
                    ipAddress = match.ipAddress,
                    preferHttps = !sp.ewsUrl.startsWith("http://", ignoreCase = true)
                )
                val updated = sp.copy(
                    ipAddress = match.ipAddress,
                    ippPort = match.ippPort,
                    ippPath = match.ippPath,
                    esclPort = match.esclPort ?: sp.esclPort,
                    esclPath = match.esclPath ?: sp.esclPath,
                    ewsUrl = updatedEws
                )
                printerDao.updatePrinter(updated)
            }
        }
    }

    suspend fun addOrSelectDiscoveredPrinter(
        discovered: DiscoveredPrinter,
        customNickname: String? = null
    ): Long = withContext(Dispatchers.IO) {
        val existing = printerDao.getAllPrinters().firstOrNull {
            it.ipAddress == discovered.ipAddress ||
                (discovered.uuid.isNotBlank() && it.uuid == discovered.uuid)
        }
        printerDao.clearDefaultFlags()
        val discoveredEws = discovered.ewsUrl.ifBlank { "https://${discovered.ipAddress}/" }
        val id = if (existing != null) {
            val resolvedEws = if (existing.ewsUrl.isBlank() || existing.ipAddress != discovered.ipAddress) {
                discoveredEws
            } else {
                WifiNetworkHelper.normalizePrinterEwsUrl(
                    rawUrl = existing.ewsUrl,
                    ipAddress = discovered.ipAddress,
                    preferHttps = !existing.ewsUrl.startsWith("http://", ignoreCase = true)
                )
            }
            val updated = existing.copy(
                nickname = customNickname?.takeIf { it.isNotBlank() } ?: existing.nickname,
                modelName = discovered.modelName.ifBlank { existing.modelName },
                discoveryName = discovered.discoveryName.ifBlank { existing.discoveryName },
                ipAddress = discovered.ipAddress,
                ippPort = discovered.ippPort,
                ippPath = discovered.ippPath,
                esclPort = discovered.esclPort ?: existing.esclPort,
                esclPath = discovered.esclPath ?: existing.esclPath,
                supportsScan = existing.supportsScan || discovered.supportsScan,
                uuid = discovered.uuid.ifBlank { existing.uuid },
                serialNumber = discovered.serialNumber.ifBlank { existing.serialNumber },
                productNumber = discovered.productNumber.ifBlank { existing.productNumber },
                ewsUrl = resolvedEws,
                isDefault = true,
                lastConnectedAt = System.currentTimeMillis()
            )
            printerDao.updatePrinter(updated)
            existing.id
        } else {
            val entity = SavedPrinterEntity(
                nickname = customNickname?.takeIf { it.isNotBlank() } ?: "My Printer",
                modelName = discovered.modelName,
                discoveryName = discovered.discoveryName,
                ipAddress = discovered.ipAddress,
                ippPort = discovered.ippPort,
                ippPath = discovered.ippPath,
                useTls = discovered.useTls,
                esclPort = discovered.esclPort,
                esclPath = discovered.esclPath,
                supportsScan = discovered.supportsScan,
                uuid = discovered.uuid,
                serialNumber = discovered.serialNumber,
                productNumber = discovered.productNumber,
                ewsUrl = discoveredEws,
                isDefault = true
            )
            printerDao.insertPrinter(entity)
        }
        printerDao.getPrinterById(id)?.let { refreshPrinterStatus(it) }
        id
    }

    suspend fun selectActivePrinter(printerId: Long) = withContext(Dispatchers.IO) {
        printerDao.setActivePrinter(printerId)
        printerDao.getPrinterById(printerId)?.let { refreshPrinterStatus(it) }
    }

    suspend fun updatePrinterSettings(printer: SavedPrinterEntity) = withContext(Dispatchers.IO) {
        printerDao.updatePrinter(printer)
    }

    suspend fun removePrinter(printer: SavedPrinterEntity) = withContext(Dispatchers.IO) {
        printerDao.deletePrinter(printer)
        val remaining = printerDao.getAllPrinters()
        if (remaining.isNotEmpty() && remaining.none { it.isDefault }) {
            printerDao.setActivePrinter(remaining.first().id)
        } else if (remaining.isEmpty()) {
            _liveState.value = LivePrinterState()
        }
    }

    suspend fun refreshPrinterStatus(printer: SavedPrinterEntity): LivePrinterState = withContext(Dispatchers.IO) {
        _liveState.value = _liveState.value.copy(isChecking = true)

        val ippDeferred = async {
            ippClient.queryPrinterStatus(printer.ipAddress, printer.ippPort, printer.ippPath, printer.useTls)
                ?: ippClient.queryPrinterStatus(printer.ipAddress, printer.ippPort, printer.ippPath, !printer.useTls)
        }
        val hpDeferred = async { hpClient.fetchHpDetails(printer.ipAddress) }
        val scanDeferred = async {
            esclClient.discoverScannerEndpoint(printer.ipAddress, printer.esclPort, printer.esclPath)
        }
        val ippJobsDeferred = async {
            ippClient.queryPrinterJobs(printer.ipAddress, printer.ippPort, printer.ippPath, printer.useTls, activeOnly = true)
        }
        val hpJobsDeferred = async {
            hpClient.fetchHpJobList(printer.ipAddress)
        }
        val ewsDeferred = async {
            WifiNetworkHelper.probePreferredEwsUrl(context, printer.ipAddress)
        }

        val ippStatus = ippDeferred.await()
        val hpDetails = hpDeferred.await()
        val scanCaps = scanDeferred.await()
        val ippActiveJobs = ippJobsDeferred.await().filter { it.isActive }
        val hpActiveJobs = hpJobsDeferred.await().filter { it.isActive }
        val probedEwsUrl = ewsDeferred.await()

        val mergedPool = buildList {
            val localTitle = inFlightJobTitle
            if (!localTitle.isNullOrBlank()) {
                add(
                    PrinterPoolJob(
                        uid = "local_transfer",
                        title = localTitle,
                        subtitle = "Streaming from phone to ${printer.ipAddress}",
                        stateLabel = "Sending",
                        isActive = true,
                        isInFlightTransfer = true
                    )
                )
            }
            ippActiveJobs.forEach { j ->
                add(
                    PrinterPoolJob(
                        uid = "ipp_${j.jobId}",
                        title = j.jobName,
                        subtitle = "IPP Job #${j.jobId} (${j.userName})",
                        stateLabel = j.stateLabel,
                        isActive = true,
                        ippJobId = j.jobId,
                        ippUser = j.userName
                    )
                )
            }
            hpActiveJobs.forEach { hj ->
                if (ippActiveJobs.none { it.jobId == hj.jobId }) {
                    add(
                        PrinterPoolJob(
                            uid = "hp_${hj.jobUrl}",
                            title = "${hj.category} Job #${hj.jobId}",
                            subtitle = "Printer Spool (${hj.jobUrl.substringAfterLast('/')})",
                            stateLabel = hj.state,
                            isActive = true,
                            hpJobUrl = hj.jobUrl
                        )
                    )
                }
            }
        }

        val isOnline = ippStatus != null || hpDetails != null || scanCaps != null
        val mergedSupplies = when {
            !hpDetails?.supplies.isNullOrEmpty() -> hpDetails!!.supplies
            !ippStatus?.supplies.isNullOrEmpty() -> ippStatus!!.supplies
            else -> buildCachedSuppliesFallback(printer)
        }

        val blackLvl = mergedSupplies.firstOrNull { !it.isTriColor && it.name.contains("black", true) }?.levelPercent
            ?: printer.cachedBlackInkLevel
        val colorLvl = mergedSupplies.firstOrNull { it.isTriColor || !it.name.contains("black", true) }?.levelPercent
            ?: printer.cachedColorInkLevel

        val esclUri = scanCaps?.baseUrl?.let { runCatching { java.net.URI(it) }.getOrNull() }
        val resolvedEsclPort = when {
            esclUri != null && esclUri.port > 0 -> esclUri.port
            esclUri?.scheme == "https" -> 443
            esclUri?.scheme == "http" -> 80
            else -> printer.esclPort
        }
        val resolvedEsclPath = esclUri?.rawPath?.trim('/')?.ifBlank { null } ?: printer.esclPath

        val resolvedDiscoveryName = hpDetails?.bonjourName?.takeIf { it.isNotBlank() }
            ?: printer.discoveryName.takeIf { it.isNotBlank() }
            ?: ippStatus?.printerName.orEmpty()

        val hasCustomEwsPathOrPort = printer.ewsUrl.isNotBlank() &&
            printer.ewsUrl != "https://${printer.ipAddress}/" &&
            printer.ewsUrl != "http://${printer.ipAddress}/"
        val resolvedPrinterEwsUrl = if (hasCustomEwsPathOrPort) {
            printer.resolvedEwsUrl()
        } else {
            probedEwsUrl
        }

        val updatedEntity = printer.copy(
            modelName = hpDetails?.modelName?.takeIf { it.isNotBlank() }
                ?: ippStatus?.makeAndModel?.takeIf { it.isNotBlank() }
                ?: printer.modelName,
            discoveryName = resolvedDiscoveryName.ifBlank { printer.discoveryName },
            serialNumber = hpDetails?.serialNumber?.takeIf { it.isNotBlank() }
                ?: scanCaps?.serialNumber?.takeIf { it.isNotBlank() }
                ?: printer.serialNumber,
            productNumber = hpDetails?.productNumber?.takeIf { it.isNotBlank() } ?: printer.productNumber,
            uuid = ippStatus?.uuid?.takeIf { it.isNotBlank() } ?: printer.uuid,
            ewsUrl = resolvedPrinterEwsUrl,
            esclPort = resolvedEsclPort,
            esclPath = resolvedEsclPath,
            supportsScan = scanCaps != null || printer.supportsScan,
            cachedBlackInkLevel = blackLvl,
            cachedColorInkLevel = colorLvl,
            supplyUpdatedAt = if (isOnline && mergedSupplies.isNotEmpty()) System.currentTimeMillis() else printer.supplyUpdatedAt,
            lastConnectedAt = if (isOnline) System.currentTimeMillis() else printer.lastConnectedAt
        )
        if (updatedEntity != printer) {
            printerDao.updatePrinter(updatedEntity)
        }

        val statusMessage = when {
            !isOnline -> "Not connected: Tap for connectivity help"
            mergedPool.isNotEmpty() && hpDetails?.statusAlert == null -> "Printing (${mergedPool.size} in pool)"
            hpDetails?.statusAlert != null -> hpDetails.statusAlert
            ippStatus != null -> ippStatus.stateMessage
            else -> "Ready on Wi-Fi"
        }

        val detailedStatus = when {
            !isOnline -> "Offline"
            mergedPool.isNotEmpty() && (hpDetails == null || hpDetails.detailedStatusText == "Ready") ->
                "Printing (${mergedPool.size} active job${if (mergedPool.size == 1) "" else "s"})"
            hpDetails != null -> hpDetails.detailedStatusText
            ippStatus != null -> ippStatus.stateMessage
            else -> "Ready"
        }

        val newState = LivePrinterState(
            isChecking = false,
            isOnline = isOnline,
            statusText = statusMessage,
            detailedStatusText = detailedStatus,
            supplies = mergedSupplies,
            supportsColor = ippStatus?.supportsColor ?: true,
            supportsDuplex = ippStatus?.supportsDuplex ?: false,
            supportedFormats = ippStatus?.supportedFormats.orEmpty(),
            scannerCapabilities = scanCaps,
            hpDetails = hpDetails ?: _liveState.value.hpDetails,
            activePoolJobs = mergedPool,
            ewsUrl = resolvedPrinterEwsUrl,
            lastCheckedAt = System.currentTimeMillis()
        )
        _liveState.value = newState
        newState
    }

    suspend fun cancelPrinterPoolJob(
        printer: SavedPrinterEntity,
        poolJob: PrinterPoolJob
    ): Boolean = withContext(Dispatchers.IO) {
        var canceledAny = false
        if (poolJob.isInFlightTransfer) {
            ippClient.abortActiveTransfer()
            canceledAny = true
        }
        if (poolJob.ippJobId != null) {
            val ok = ippClient.cancelIppJob(
                host = printer.ipAddress,
                port = printer.ippPort,
                ippPath = printer.ippPath,
                useTls = printer.useTls,
                jobId = poolJob.ippJobId,
                requestingUser = poolJob.ippUser
            )
            canceledAny = canceledAny || ok
        }
        if (poolJob.hpJobUrl != null) {
            val ok = hpClient.cancelHpHardwareJob(printer.ipAddress, poolJob.hpJobUrl)
            canceledAny = canceledAny || ok
        } else {
            // Also cancel any active HP hardware print job if linked to an IPP or in-flight transfer
            hpClient.fetchHpJobList(printer.ipAddress)
                .filter { it.isActive }
                .forEach { hj ->
                    if (hpClient.cancelHpHardwareJob(printer.ipAddress, hj.jobUrl)) {
                        canceledAny = true
                    }
                }
        }
        refreshPrinterStatus(printer)
        canceledAny
    }

    suspend fun cancelAllPrinterPoolJobs(printer: SavedPrinterEntity): Int = withContext(Dispatchers.IO) {
        var count = 0
        if (inFlightJobTitle != null) {
            ippClient.abortActiveTransfer()
            count++
        }
        val ippJobs = ippClient.queryPrinterJobs(
            printer.ipAddress,
            printer.ippPort,
            printer.ippPath,
            printer.useTls,
            activeOnly = true
        ).filter { it.isActive }
        for (ij in ippJobs) {
            if (ippClient.cancelIppJob(printer.ipAddress, printer.ippPort, printer.ippPath, printer.useTls, ij.jobId, ij.userName)) {
                count++
            }
        }
        val hpJobs = hpClient.fetchHpJobList(printer.ipAddress).filter { it.isActive }
        for (hj in hpJobs) {
            if (hpClient.cancelHpHardwareJob(printer.ipAddress, hj.jobUrl)) {
                count++
            }
        }
        refreshPrinterStatus(printer)
        count
    }

    /**
     * Prints one of the 5 Reports from the "Reports" screen:
     * 1. On HP printers supporting LEDM InternalPrintDyn, triggers the genuine firmware internal report page.
     * 2. On other IPP printers, generates a clean report PDF with live telemetry and prints it over IPP.
     */
    suspend fun printPrinterReport(
        printer: SavedPrinterEntity,
        reportKind: PrinterReportKind
    ): PrintResult = withContext(Dispatchers.IO) {
        val dbJobId = jobDao.insertJob(
            PrintScanJobEntity(
                printerName = printer.nickname,
                jobTitle = reportKind.title,
                jobType = "REPORT",
                status = "RUNNING",
                statusDetail = "Requesting ${reportKind.title}...",
                pageCount = 1
            )
        )

        val triggeredNatively = hpClient.triggerInternalReport(printer.ipAddress, reportKind.hpJobType)
        if (triggeredNatively) {
            jobDao.updateJob(
                PrintScanJobEntity(
                    id = dbJobId,
                    printerName = printer.nickname,
                    jobTitle = reportKind.title,
                    jobType = "REPORT",
                    status = "COMPLETED",
                    statusDetail = "Printing ${reportKind.title} on printer",
                    pageCount = 1
                )
            )
            return@withContext PrintResult(true, "Printing ${reportKind.title} on ${printer.nickname}")
        }

        // Fallback for non-HP printers: generate and send report over IPP
        val pdfFile = if (reportKind == PrinterReportKind.PQ_DIAGNOSTICS) {
            DocumentProcessor.createDiagnosticTestPagePdf(context, printer.modelName, printer.ipAddress)
        } else {
            val hp = _liveState.value.hpDetails
            val net = hp?.network
            val summaryText = buildString {
                appendLine("${reportKind.title} — ${printer.modelName}")
                appendLine("==================================================")
                appendLine("Name: ${hp?.bonjourName?.ifBlank { printer.discoveryName } ?: printer.discoveryName}")
                appendLine("Model Name: ${printer.modelName}")
                appendLine("Status: ${_liveState.value.detailedStatusText}")
                appendLine("IP Address: ${printer.ipAddress}")
                appendLine("Host Name: ${hp?.hostName.orEmpty().ifBlank { "—" }}")
                appendLine("Product Number: ${printer.productNumber.ifBlank { "—" }}")
                appendLine("Serial Number: ${printer.serialNumber.ifBlank { "—" }}")
                appendLine("Firmware Version: ${hp?.firmwareVersion.orEmpty().ifBlank { "—" }}")
                appendLine("Wireless Status: ${if (net?.wirelessConnected != false) "Connected" else "Disconnected"}")
                appendLine("Network Name (SSID): ${net?.ssid.orEmpty().ifBlank { "—" }}")
                appendLine("MAC Address: ${net?.macAddress.orEmpty().ifBlank { "—" }}")
            }
            DocumentProcessor.renderTextOrHtmlToPdf(context, summaryText, isHtml = false, title = reportKind.title)
        }

        val res = printPdfFile(
            printer = printer,
            pdfFile = pdfFile,
            pageIndices = null,
            jobRequest = PrintJobRequest(
                jobName = reportKind.title,
                copies = 1,
                color = true,
                duplex = false,
                mediaSize = printer.defaultPaperSize,
                quality = 4,
                dpi = 150
            ),
            jobTypeLabel = "REPORT"
        )
        jobDao.updateJob(
            PrintScanJobEntity(
                id = dbJobId,
                printerName = printer.nickname,
                jobTitle = reportKind.title,
                jobType = "REPORT",
                status = if (res.success) "COMPLETED" else "FAILED",
                statusDetail = res.message,
                pageCount = 1
            )
        )
        res
    }

    private fun buildCachedSuppliesFallback(printer: SavedPrinterEntity): List<SupplyCartridge> {
        val list = mutableListOf<SupplyCartridge>()
        if (printer.cachedColorInkLevel >= 0) {
            list.add(SupplyCartridge("Tri-Color Ink", printer.cachedColorInkLevel, "#7C4DFF", isTriColor = true))
        }
        if (printer.cachedBlackInkLevel >= 0) {
            list.add(SupplyCartridge("Black Ink", printer.cachedBlackInkLevel, "#212121", isTriColor = false))
        }
        return list
    }

    suspend fun scanPageFromPrinter(
        printer: SavedPrinterEntity,
        settings: ScanSettings,
        onProgress: (com.myprinter.app.pdf.LiveScanFrame) -> Unit = {}
    ): ScanOutcome = withContext(Dispatchers.IO) {
        val caps = esclClient.getCachedCapabilities(printer.ipAddress)
            ?: _liveState.value.scannerCapabilities?.takeIf { it.baseUrl.contains(printer.ipAddress) }
            ?: esclClient.discoverScannerEndpoint(printer.ipAddress, printer.esclPort, printer.esclPath)
            ?: return@withContext ScanOutcome.Error(
                "Could not reach the scanner on ${printer.nickname} (${printer.ipAddress}). Ensure the printer is awake and on the same Wi-Fi network."
            )

        val (_, destFile) = DocumentProcessor.allocateTempScanFile(context)
        esclClient.scanSinglePageToFile(
            capabilities = caps,
            settings = settings,
            destFile = destFile,
            allocateExtraPageFile = { DocumentProcessor.allocateTempScanFile(context).second },
            onProgress = onProgress
        )
    }

    fun cancelActiveScan() {
        esclClient.cancelActiveScan()
    }

    suspend fun saveGeneratedScanPdf(
        printerName: String,
        title: String,
        pages: List<EditableScanPage>,
        enableOcr: Boolean,
        idCardMode: Boolean
    ): Pair<ScannedDocumentEntity, GeneratedPdfResult> = withContext(Dispatchers.IO) {
        val jobId = jobDao.insertJob(
            PrintScanJobEntity(
                printerName = printerName,
                jobTitle = title,
                jobType = "SCAN",
                status = "RUNNING",
                statusDetail = "Building ${pages.size}-page PDF...",
                pageCount = pages.size
            )
        )
        val generated = DocumentProcessor.generatePdfFromPages(
            context = context,
            pages = pages,
            documentTitle = title,
            enableOcr = enableOcr,
            idCardTwoSidedMode = idCardMode
        )
        val docEntity = ScannedDocumentEntity(
            title = generated.pdfFile.nameWithoutExtension,
            filePath = generated.pdfFile.absolutePath,
            pageCount = generated.pageCount,
            sizeBytes = generated.pdfFile.length(),
            ocrText = generated.extractedText,
            hasOcrLayer = generated.hasOcr
        )
        val docId = docDao.insertDocument(docEntity)
        jobDao.updateJob(
            PrintScanJobEntity(
                id = jobId,
                printerName = printerName,
                jobTitle = docEntity.title,
                jobType = "SCAN",
                status = "COMPLETED",
                statusDetail = "Saved PDF (${generated.pageCount} page${if (generated.pageCount == 1) "" else "s"})",
                pageCount = generated.pageCount,
                outputFilePath = generated.pdfFile.absolutePath
            )
        )
        docEntity.copy(id = docId) to generated
    }

    suspend fun deleteScannedDocument(doc: ScannedDocumentEntity) = withContext(Dispatchers.IO) {
        runCatching { File(doc.filePath).delete() }
        docDao.deleteDocument(doc)
    }

    suspend fun printPdfFile(
        printer: SavedPrinterEntity,
        pdfFile: File,
        pageIndices: List<Int>?,
        jobRequest: PrintJobRequest,
        jobTypeLabel: String = "PRINT"
    ): PrintResult = withContext(Dispatchers.IO) {
        val totalPages = pageIndices?.size ?: DocumentProcessor.getPdfPageCount(pdfFile)
        val dbJobId = jobDao.insertJob(
            PrintScanJobEntity(
                printerName = printer.nickname,
                jobTitle = jobRequest.jobName,
                jobType = jobTypeLabel,
                status = "RUNNING",
                statusDetail = "Sending to ${printer.ipAddress}...",
                pageCount = totalPages
            )
        )

        val liveFormats = _liveState.value.supportedFormats.ifEmpty {
            ippClient.queryPrinterStatus(printer.ipAddress, printer.ippPort, printer.ippPath, printer.useTls)
                ?.supportedFormats.orEmpty()
        }

        val totalInDoc = DocumentProcessor.getPdfPageCount(pdfFile)
        val isFullUnmodifiedDoc = (pageIndices == null || pageIndices.size == totalInDoc) && !jobRequest.landscape
        val rawPdf = if (isFullUnmodifiedDoc) pdfFile.readBytes() else null

        inFlightJobTitle = jobRequest.jobName
        val res = try {
            ippClient.sendPdfOrRasterJob(
                host = printer.ipAddress,
                port = printer.ippPort,
                ippPath = printer.ippPath,
                useTls = printer.useTls,
                supportedFormats = liveFormats,
                rawPdfBytes = rawPdf,
                pageBitmapsProvider = {
                    DocumentProcessor.renderPdfPagesSequence(pdfFile, pageIndices, dpi = jobRequest.dpi)
                },
                singleJpegBytes = null,
                jobRequest = jobRequest
            )
        } finally {
            inFlightJobTitle = null
        }

        val finalStatus = when {
            res.success -> "COMPLETED"
            res.message.contains("canceled", ignoreCase = true) -> "CANCELED"
            else -> "FAILED"
        }

        jobDao.updateJob(
            PrintScanJobEntity(
                id = dbJobId,
                printerName = printer.nickname,
                jobTitle = jobRequest.jobName,
                jobType = jobTypeLabel,
                status = finalStatus,
                statusDetail = res.message,
                pageCount = totalPages
            )
        )
        res
    }

    suspend fun printPhotoBitmap(
        printer: SavedPrinterEntity,
        bitmap: Bitmap,
        fitFillCrop: Boolean,
        jobRequest: PrintJobRequest
    ): PrintResult = withContext(Dispatchers.IO) {
        val dbJobId = jobDao.insertJob(
            PrintScanJobEntity(
                printerName = printer.nickname,
                jobTitle = jobRequest.jobName,
                jobType = "PRINT",
                status = "RUNNING",
                statusDetail = "Sending photo to ${printer.ipAddress}...",
                pageCount = 1
            )
        )

        val composedBitmap = composePhotoForMedia(bitmap, jobRequest.mediaSize, jobRequest.landscape, fitFillCrop, jobRequest.dpi)
        val jpegBytes = ByteArrayOutputStream().use { baos ->
            composedBitmap.compress(Bitmap.CompressFormat.JPEG, 94, baos)
            baos.toByteArray()
        }

        val liveFormats = _liveState.value.supportedFormats.ifEmpty {
            ippClient.queryPrinterStatus(printer.ipAddress, printer.ippPort, printer.ippPath, printer.useTls)
                ?.supportedFormats.orEmpty()
        }

        inFlightJobTitle = jobRequest.jobName
        val res = try {
            ippClient.sendPdfOrRasterJob(
                host = printer.ipAddress,
                port = printer.ippPort,
                ippPath = printer.ippPath,
                useTls = printer.useTls,
                supportedFormats = liveFormats,
                rawPdfBytes = null,
                pageBitmapsProvider = {
                    1 to sequenceOf(composedBitmap)
                },
                singleJpegBytes = if (jobRequest.color) jpegBytes else null,
                jobRequest = jobRequest
            )
        } finally {
            inFlightJobTitle = null
        }

        if (composedBitmap !== bitmap) composedBitmap.recycle()

        val finalStatus = when {
            res.success -> "COMPLETED"
            res.message.contains("canceled", ignoreCase = true) -> "CANCELED"
            else -> "FAILED"
        }

        jobDao.updateJob(
            PrintScanJobEntity(
                id = dbJobId,
                printerName = printer.nickname,
                jobTitle = jobRequest.jobName,
                jobType = "PRINT",
                status = finalStatus,
                statusDetail = res.message,
                pageCount = 1
            )
        )
        res
    }

    private fun composePhotoForMedia(
        src: Bitmap,
        media: String,
        landscape: Boolean,
        fillCrop: Boolean,
        dpi: Int
    ): Bitmap {
        val (wIn, hIn) = when {
            media.contains("4x6") -> 4.0 to 6.0
            media.contains("5x7") -> 5.0 to 7.0
            media.contains("letter") -> 8.5 to 11.0
            else -> 8.27 to 11.69
        }
        val targetW = (((if (landscape) hIn else wIn) * dpi).toInt()).coerceAtLeast(100)
        val targetH = (((if (landscape) wIn else hIn) * dpi).toInt()).coerceAtLeast(100)

        val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)

        val scale = if (fillCrop) {
            maxOf(targetW.toFloat() / src.width, targetH.toFloat() / src.height)
        } else {
            minOf(targetW.toFloat() / src.width, targetH.toFloat() / src.height)
        }
        val dw = src.width * scale
        val dh = src.height * scale
        val left = (targetW - dw) / 2f
        val top = (targetH - dh) / 2f
        canvas.drawBitmap(src, null, RectF(left, top, left + dw, top + dh), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    suspend fun saveCustomShortcut(shortcut: ShortcutEntity) = withContext(Dispatchers.IO) {
        shortcutDao.insertShortcut(shortcut)
    }

    suspend fun deleteShortcut(shortcut: ShortcutEntity) = withContext(Dispatchers.IO) {
        shortcutDao.deleteShortcut(shortcut)
    }

    suspend fun clearJobHistory() = withContext(Dispatchers.IO) {
        jobDao.clearCompletedJobs()
    }

    suspend fun copyUriToCacheFile(uri: Uri, fallbackName: String): File? = withContext(Dispatchers.IO) {
        return@withContext try {
            val out = File(context.cacheDir, fallbackName)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(out).use { fos -> input.copyTo(fos) }
            }
            out
        } catch (_: Exception) {
            null
        }
    }
}

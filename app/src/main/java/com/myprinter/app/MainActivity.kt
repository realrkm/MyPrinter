package com.myprinter.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.myprinter.app.network.ScanColorMode
import com.myprinter.app.ui.screens.CameraCaptureScreen
import com.myprinter.app.ui.screens.HomeDashboardScreen
import com.myprinter.app.ui.screens.PrintDashboardScreen
import com.myprinter.app.ui.screens.PrintPreviewScreen
import com.myprinter.app.ui.screens.PrinterDiscoveryScreen
import com.myprinter.app.ui.screens.PrinterEwsScreen
import com.myprinter.app.ui.screens.PrinterGeneralInfoScreen
import com.myprinter.app.ui.screens.PrinterInformationMenuScreen
import com.myprinter.app.ui.screens.PrinterNetworkInfoScreen
import com.myprinter.app.ui.screens.PrinterReportsScreen
import com.myprinter.app.ui.screens.PrinterSettingsScreen
import com.myprinter.app.ui.screens.ScanStudioScreen
import com.myprinter.app.ui.screens.ScannedDocumentsTabScreen
import com.myprinter.app.ui.screens.ShortcutsScreen
import com.myprinter.app.ui.theme.HpElectricBlue
import com.myprinter.app.ui.theme.MyPrinterTheme
import com.myprinter.app.viewmodel.MainViewModel
import java.io.File

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val initialRoute = consumeIncomingPrintOrScanIntent(intent)

        setContent {
            MyPrinterTheme {
                MyPrinterRootApp(
                    viewModel = viewModel,
                    startDestination = initialRoute ?: "home"
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeIncomingPrintOrScanIntent(intent)
    }

    private fun consumeIncomingPrintOrScanIntent(intent: Intent?): String? {
        if (intent == null) return null
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val streamUri = parcelableExtraUri(intent)
                if (streamUri != null) {
                    viewModel.preparePrintFromUri(streamUri)
                    return "print_preview"
                }
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                if (!sharedText.isNullOrBlank()) {
                    viewModel.preparePrintFromSharedText(sharedText)
                    return "print_preview"
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = parcelableExtraUriList(intent)
                if (uris.isNotEmpty()) {
                    viewModel.resetScanStudio()
                    viewModel.addGalleryImagesToScanStudio(uris)
                    return "scan_studio"
                }
            }
            Intent.ACTION_VIEW -> {
                val dataUri = intent.data
                if (dataUri != null) {
                    viewModel.preparePrintFromUri(dataUri)
                    return "print_preview"
                }
            }
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun parcelableExtraUri(intent: Intent): Uri? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
    }

    @Suppress("DEPRECATION")
    private fun parcelableExtraUriList(intent: Intent): List<Uri> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        } else {
            intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        }
    }
}

@Composable
private fun MyPrinterRootApp(
    viewModel: MainViewModel,
    startDestination: String
) {
    val context = LocalContext.current
    val navController: NavHostController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route ?: startDestination

    val printers by viewModel.savedPrinters.collectAsStateWithLifecycle()
    val activePrinter = printers.firstOrNull { it.isDefault } ?: printers.firstOrNull()
    val liveState by viewModel.livePrinterState.collectAsStateWithLifecycle()
    val discovered by viewModel.discoveredPrinters.collectAsStateWithLifecycle()
    val isDiscovering by viewModel.isDiscovering.collectAsStateWithLifecycle()
    val isProbingIp by viewModel.isProbingManualIp.collectAsStateWithLifecycle()
    val scanState by viewModel.scanStudio.collectAsStateWithLifecycle()
    val printState by viewModel.printStudio.collectAsStateWithLifecycle()
    val docs by viewModel.scannedDocuments.collectAsStateWithLifecycle()
    val jobs by viewModel.recentJobs.collectAsStateWithLifecycle()
    val shortcuts by viewModel.shortcuts.collectAsStateWithLifecycle()
    val overrideEwsUrl by viewModel.overrideEwsUrl.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.toastEvents.collect { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    val showBottomPill = currentRoute == "home" || currentRoute == "documents"

    Scaffold(
        modifier = Modifier.fillMaxSize()
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize()) {
            NavHost(
                navController = navController,
                startDestination = startDestination,
                modifier = Modifier.fillMaxSize()
            ) {
                composable("home") {
                    HomeDashboardScreen(
                        printers = printers,
                        activePrinter = activePrinter,
                        liveState = liveState,
                        wifiDiagnosticsProvider = { viewModel.getWifiDiagnostics() },
                        onOpenDiscovery = { navController.navigate("discovery") },
                        onRefreshPrinter = { viewModel.refreshActivePrinter() },
                        onSelectPrinter = { viewModel.selectSavedPrinter(it) },
                        onUpdateNickname = { p, name -> viewModel.updatePrinterNickname(p, name) },
                        onRemovePrinter = { viewModel.removePrinter(it) },
                        onPrinterScanClick = {
                            viewModel.resetScanStudio()
                            navController.navigate("scan_studio")
                        },
                        onCameraScanClick = {
                            viewModel.resetScanStudio()
                            navController.navigate("scan_studio")
                            navController.navigate("camera_capture")
                        },
                        onPrintDocumentClick = {
                            viewModel.openBlankPrintStudio(isPhotoMode = false)
                            navController.navigate("print_preview")
                        },
                        onPrintPhotoClick = {
                            viewModel.openBlankPrintStudio(isPhotoMode = true)
                            navController.navigate("print_preview")
                        },
                        onCopyClick = {
                            viewModel.resetScanStudio(copyMode = true)
                            navController.navigate("scan_studio")
                        },
                        onShortcutsClick = { navController.navigate("shortcuts") },
                        onPrintDashboardClick = { navController.navigate("jobs") },
                        onPrintDiagnosticTestPage = { viewModel.printDiagnosticTestPage() },
                        onOpenPrinterSettings = { navController.navigate("printer_settings") },
                        onOpenPrinterInformation = { navController.navigate("printer_info") },
                        onOpenEwsWebConsole = {
                            if (viewModel.prepareEwsNavigation(null)) {
                                navController.navigate("printer_ews")
                            }
                        },
                        bottomPadding = innerPadding
                    )
                }

                composable("printer_info") {
                    PrinterInformationMenuScreen(
                        isRefreshing = liveState.isChecking,
                        onRefreshLatest = { viewModel.refreshActivePrinter() },
                        onOpenGeneral = { navController.navigate("printer_info_general") },
                        onOpenNetwork = { navController.navigate("printer_info_network") },
                        onOpenReports = { navController.navigate("printer_info_reports") },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable("printer_info_general") {
                    if (activePrinter != null) {
                        PrinterGeneralInfoScreen(
                            printer = activePrinter,
                            liveState = liveState,
                            onBackToPrinterInfo = { navController.popBackStack() }
                        )
                    }
                }

                composable("printer_info_network") {
                    if (activePrinter != null) {
                        PrinterNetworkInfoScreen(
                            printer = activePrinter,
                            liveState = liveState,
                            onBackToPrinterInfo = { navController.popBackStack() }
                        )
                    }
                }

                composable("printer_info_reports") {
                    val activeRep by viewModel.activePrintingReport.collectAsStateWithLifecycle()
                    PrinterReportsScreen(
                        activePrintingReport = activeRep,
                        onPrintReport = { kind -> viewModel.printPrinterReport(kind) },
                        onBackToPrinterInfo = { navController.popBackStack() }
                    )
                }

                composable("documents") {
                    ScannedDocumentsTabScreen(
                        documents = docs,
                        onPrintDocument = { file, title ->
                            viewModel.preparePrintFromPdfFile(file, title)
                            navController.navigate("print_preview")
                        },
                        onExportDownloads = { viewModel.exportDocumentToDownloads(it) },
                        onDeleteDocument = { viewModel.deleteDocument(it) },
                        onStartNewScan = {
                            viewModel.resetScanStudio()
                            navController.navigate("scan_studio")
                        },
                        bottomPadding = innerPadding
                    )
                }

                composable("discovery") {
                    PrinterDiscoveryScreen(
                        discoveredPrinters = discovered,
                        isScanning = isDiscovering,
                        isProbingManualIp = isProbingIp,
                        wifiDiagnostics = viewModel.getWifiDiagnostics(),
                        onStartScan = { viewModel.startLanDiscovery() },
                        onConnectPrinter = { p ->
                            viewModel.connectDiscoveredPrinter(p) {
                                navController.popBackStack()
                            }
                        },
                        onConnectManualIp = { ip, nick ->
                            viewModel.connectManualIp(ip, nick) {
                                navController.popBackStack()
                            }
                        },
                        onBack = {
                            viewModel.stopLanDiscovery()
                            navController.popBackStack()
                        }
                    )
                }

                composable("scan_studio") {
                    ScanStudioScreen(
                        activePrinter = activePrinter,
                        hasAdf = liveState.scannerCapabilities?.hasAdf == true,
                        state = scanState,
                        onUpdateState = { viewModel.updateScanStudioConfig(it) },
                        onScanFromPrinter = { viewModel.triggerPrinterScanPage() },
                        onCancelScan = { viewModel.cancelPrinterScan() },
                        onOpenCamera = { navController.navigate("camera_capture") },
                        onImportImages = { viewModel.addGalleryImagesToScanStudio(it) },
                        onRotatePage = { viewModel.rotateSelectedScanPage() },
                        onFilterSelected = { viewModel.setSelectedScanPageFilter(it) },
                        onCropChanged = { viewModel.setSelectedScanPageCrop(it) },
                        onMovePage = { viewModel.moveSelectedScanPage(it) },
                        onDeletePage = { viewModel.deleteSelectedScanPage() },
                        onSavePdf = {
                            viewModel.finalizeScanToPdf(context) {
                                navController.navigate("documents") {
                                    popUpTo("home") { saveState = true }
                                }
                            }
                        },
                        onPrintPdf = {
                            viewModel.updateScanStudioConfig { it.copy(autoShareAfterSave = false, autoPrintCopyMode = false) }
                            viewModel.finalizeScanToPdf(context) { savedDoc ->
                                viewModel.preparePrintFromPdfFile(File(savedDoc.filePath), savedDoc.title)
                                navController.navigate("print_preview")
                            }
                        },
                        onOpenShortcuts = { navController.navigate("shortcuts") },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable("camera_capture") {
                    CameraCaptureScreen(
                        onBitmapCaptured = { bmp ->
                            viewModel.addCapturedBitmapToScanStudio(bmp)
                            navController.popBackStack()
                        },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable("print_preview") {
                    PrintPreviewScreen(
                        printers = printers,
                        activePrinter = activePrinter,
                        isPrinterOnline = liveState.isOnline,
                        state = printState,
                        onPickUri = { uri ->
                            viewModel.preparePrintFromUri(uri, forcePhotoMode = printState.isPhotoMode)
                        },
                        onSelectPrinter = { viewModel.selectSavedPrinter(it) },
                        onOpenDiscovery = { navController.navigate("discovery") },
                        onUpdateConfig = { viewModel.updatePrintStudioConfig(it) },
                        onPrintNow = {
                            viewModel.executePrintJob {
                                navController.navigate("jobs")
                            }
                        },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable("shortcuts") {
                    ShortcutsScreen(
                        shortcuts = shortcuts,
                        onRunShortcut = { sc ->
                            val cm = runCatching { ScanColorMode.valueOf(sc.scanColorMode) }
                                .getOrDefault(ScanColorMode.COLOR)
                            viewModel.resetScanStudio(
                                copyMode = sc.autoPrint || sc.actionType == "QUICK_COPY",
                                idCardMode = sc.actionType == "ID_CARD_2SIDE",
                                autoShare = sc.autoShare || sc.actionType == "SCAN_SHARE",
                                presetColor = cm,
                                presetDpi = sc.scanDpi,
                                enableOcr = sc.enableOcr
                            )
                            navController.navigate("scan_studio")
                            if (activePrinter != null) {
                                viewModel.triggerPrinterScanPage()
                            }
                        },
                        onCreateShortcut = { title, colorMode, dpi, share, print, ocr ->
                            viewModel.addCustomShortcut(title, colorMode, dpi, share, print, ocr)
                        },
                        onDeleteShortcut = { viewModel.removeShortcut(it) },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable("jobs") {
                    val isCanceling by viewModel.isCancelingPoolJob.collectAsStateWithLifecycle()
                    PrintDashboardScreen(
                        activePrinter = activePrinter,
                        liveState = liveState,
                        isCancelingJob = isCanceling,
                        jobs = jobs,
                        onRefreshStatusAndPool = { viewModel.refreshActivePrinter() },
                        onCancelPoolJob = { viewModel.cancelSinglePoolJob(it) },
                        onCancelAllPoolJobs = { viewModel.cancelAllActivePrintJobs() },
                        onClearCompleted = { viewModel.clearCompletedJobs() },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable("printer_settings") {
                    if (activePrinter != null) {
                        PrinterSettingsScreen(
                            printer = activePrinter,
                            onSave = { viewModel.savePrinterSettings(it) },
                            onOpenEws = { configuredEwsUrl ->
                                if (viewModel.prepareEwsNavigation(configuredEwsUrl)) {
                                    navController.navigate("printer_ews")
                                }
                            },
                            onBack = { navController.popBackStack() }
                        )
                    }
                }

                composable("printer_ews") {
                    val resolvedUrl = overrideEwsUrl
                        ?: activePrinter?.resolvedEwsUrl()
                        ?: liveState.ewsUrl
                        ?: "https://127.0.0.1/"
                    PrinterEwsScreen(
                        printerName = activePrinter?.nickname ?: "Printer",
                        ewsUrl = resolvedUrl,
                        onBack = {
                            viewModel.clearEwsOverride()
                            navController.popBackStack()
                        }
                    )
                }
            }

            // Frosted Gray Floating Dual-Tab Pill (Exact match to HP Screenshots 1 & 3)
            if (showBottomPill) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color(0xFFDADCE7).copy(alpha = 0.96f),
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 14.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FloatingPillTab(
                            selected = currentRoute == "home",
                            icon = Icons.Default.Devices,
                            contentDesc = "My Printer",
                            onClick = {
                                if (currentRoute != "home") {
                                    navController.navigate("home") {
                                        popUpTo("home") { inclusive = true }
                                    }
                                }
                            }
                        )
                        FloatingPillTab(
                            selected = currentRoute == "documents",
                            icon = Icons.Default.FolderCopy,
                            contentDesc = "Scanned PDFs",
                            onClick = {
                                if (currentRoute != "documents") {
                                    navController.navigate("documents") {
                                        popUpTo("home")
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingPillTab(
    selected: Boolean,
    icon: ImageVector,
    contentDesc: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(if (selected) HpElectricBlue else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDesc,
            tint = if (selected) Color.White else Color(0xFF1F2330),
            modifier = Modifier.size(20.dp)
        )
    }
}

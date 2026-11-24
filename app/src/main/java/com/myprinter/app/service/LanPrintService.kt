package com.myprinter.app.service

import android.os.ParcelFileDescriptor
import android.print.PrintAttributes
import android.print.PrinterCapabilitiesInfo
import android.print.PrinterId
import android.print.PrinterInfo
import android.printservice.PrintJob
import android.printservice.PrintService
import android.printservice.PrinterDiscoverySession
import com.myprinter.app.MyPrinterApp
import com.myprinter.app.data.AppDatabase
import com.myprinter.app.data.SavedPrinterEntity
import com.myprinter.app.network.PrintJobRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Integrates MyPrinter directly into Android's OS-wide Print Framework so users can print
 * from WhatsApp, Chrome, Gmail, WPS/Word, or any Android app directly to their LAN Wi-Fi printers.
 */
class LanPrintService : PrintService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreatePrinterDiscoverySession(): PrinterDiscoverySession {
        return LanDiscoverySession()
    }

    override fun onRequestCancelPrintJob(printJob: PrintJob) {
        printJob.cancel()
    }

    override fun onPrintJobQueued(printJob: PrintJob) {
        val printerId = printJob.info.printerId ?: run {
            printJob.fail("No printer selected")
            return
        }
        printJob.start()

        // Copy system print job FD synchronously on main thread before backgrounding
        val tempPdf = File(cacheDir, "sys_print_${System.currentTimeMillis()}.pdf")
        val dataFd = printJob.document.data
        if (dataFd == null) {
            printJob.fail("Unable to read print document stream")
            return
        }
        try {
            ParcelFileDescriptor.AutoCloseInputStream(dataFd).use { input ->
                FileOutputStream(tempPdf).use { out -> input.copyTo(out) }
            }
        } catch (e: Exception) {
            printJob.fail("Failed reading print data: ${e.localizedMessage}")
            return
        }

        val info = printJob.info
        val attrs = info.attributes
        val isColor = attrs.colorMode != PrintAttributes.COLOR_MODE_MONOCHROME
        val isDuplex = attrs.duplexMode != PrintAttributes.DUPLEX_MODE_NONE
        val mediaId = attrs.mediaSize?.id.orEmpty()
        val mediaKeyword = when {
            mediaId.contains("LETTER", true) -> "na_letter_8.5x11in"
            mediaId.contains("LEGAL", true) -> "na_legal_8.5x14in"
            mediaId.contains("4X6", true) -> "na_index-4x6_4x6in"
            else -> "iso_a4_210x297mm"
        }
        val landscape = attrs.mediaSize?.isPortrait == false
        val copies = info.copies.coerceAtLeast(1)
        val docName = printJob.document.info.name.ifBlank { "Android Print Job" }

        val localId = printerId.localId // format: "ip:<ip>"
        val ip = localId.removePrefix("ip:")

        serviceScope.launch {
            val app = application as MyPrinterApp
            val db = AppDatabase.getInstance(this@LanPrintService)
            val saved = db.printerDao().getAllPrinters().firstOrNull { it.ipAddress == ip }
                ?: SavedPrinterEntity(
                    nickname = ip,
                    modelName = "Wi-Fi Printer ($ip)",
                    discoveryName = ip,
                    ipAddress = ip
                )

            val requestedDpi = attrs.resolution?.horizontalDpi ?: if (saved.defaultPrintQuality >= 5) 300 else 150
            val requestedQuality = if (requestedDpi >= 300) 5 else saved.defaultPrintQuality

            val result = app.repository.printPdfFile(
                printer = saved,
                pdfFile = tempPdf,
                pageIndices = null,
                jobRequest = PrintJobRequest(
                    jobName = docName,
                    copies = copies,
                    color = isColor,
                    duplex = isDuplex,
                    mediaSize = mediaKeyword,
                    quality = requestedQuality,
                    dpi = requestedDpi,
                    landscape = landscape
                ),
                jobTypeLabel = "SYSTEM PRINT"
            )
            tempPdf.delete()

            launch(Dispatchers.Main) {
                if (result.success) {
                    printJob.complete()
                } else {
                    printJob.fail(result.message)
                }
            }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private inner class LanDiscoverySession : PrinterDiscoverySession() {
        private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

        override fun onStartPrinterDiscovery(priorityList: MutableList<PrinterId>) {
            val app = application as MyPrinterApp
            app.repository.discoveryManager.startDiscovery(includeSubnetSweep = false)

            sessionScope.launch {
                val db = AppDatabase.getInstance(this@LanPrintService)
                val saved = withContextIo { db.printerDao().getAllPrinters() }
                publishPrinters(saved.map { it.ipAddress to "${it.nickname} (${it.modelName})" })

                app.repository.discoveryManager.discoveredPrinters.collect { disc ->
                    val merged = LinkedHashMap<String, String>()
                    saved.forEach { merged[it.ipAddress] = "${it.nickname} (${it.modelName})" }
                    disc.forEach { d ->
                        if (!merged.containsKey(d.ipAddress)) {
                            merged[d.ipAddress] = "${d.modelName} (${d.ipAddress})"
                        }
                    }
                    publishPrinters(merged.entries.map { it.key to it.value })
                }
            }
        }

        private fun publishPrinters(entries: List<Pair<String, String>>) {
            val infos = entries.map { (ip, displayName) ->
                val pid = generatePrinterId("ip:$ip")
                val caps = PrinterCapabilitiesInfo.Builder(pid)
                    .addMediaSize(PrintAttributes.MediaSize.ISO_A4, true)
                    .addMediaSize(PrintAttributes.MediaSize.NA_LETTER, false)
                    .addMediaSize(PrintAttributes.MediaSize.NA_INDEX_4X6, false)
                    .addResolution(PrintAttributes.Resolution("150dpi", "Standard (150 DPI)", 150, 150), false)
                    .addResolution(PrintAttributes.Resolution("300dpi", "High Quality (300 DPI)", 300, 300), true)
                    .setColorModes(
                        PrintAttributes.COLOR_MODE_COLOR or PrintAttributes.COLOR_MODE_MONOCHROME,
                        PrintAttributes.COLOR_MODE_COLOR
                    )
                    .setDuplexModes(
                        PrintAttributes.DUPLEX_MODE_NONE or PrintAttributes.DUPLEX_MODE_LONG_EDGE,
                        PrintAttributes.DUPLEX_MODE_NONE
                    )
                    .build()

                PrinterInfo.Builder(pid, displayName, PrinterInfo.STATUS_IDLE)
                    .setDescription("LAN Wi-Fi Printer at $ip")
                    .setCapabilities(caps)
                    .build()
            }
            addPrinters(infos)
        }

        override fun onStopPrinterDiscovery() {
            val app = application as MyPrinterApp
            app.repository.discoveryManager.stopDiscovery()
        }

        override fun onValidatePrinters(printerIds: MutableList<PrinterId>) = Unit

        override fun onStartPrinterStateTracking(printerId: PrinterId) {
            val existing = printers.firstOrNull { it.id == printerId } ?: return
            addPrinters(listOf(existing))
        }

        override fun onStopPrinterStateTracking(printerId: PrinterId) = Unit

        override fun onDestroy() {
            sessionScope.cancel()
        }

        private suspend fun <T> withContextIo(block: suspend () -> T): T =
            kotlinx.coroutines.withContext(Dispatchers.IO) { block() }
    }
}

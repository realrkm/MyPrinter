package com.myprinter.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.myprinter.app.network.WifiNetworkHelper

@Entity(tableName = "saved_printers")
data class SavedPrinterEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val nickname: String = "My Printer",
    val modelName: String,
    val discoveryName: String,
    val ipAddress: String,
    val ippPort: Int = 631,
    val ippPath: String = "/ipp/print",
    val useTls: Boolean = false,
    val esclPort: Int? = null,
    val esclPath: String? = null,
    val supportsScan: Boolean = true,
    val uuid: String = "",
    val serialNumber: String = "",
    val productNumber: String = "",
    val ewsUrl: String = "",
    val isDefault: Boolean = false,
    val lastConnectedAt: Long = System.currentTimeMillis(),
    // Saved default print & scan settings per printer
    val defaultPaperSize: String = "iso_a4_210x297mm",
    val defaultColor: Boolean = true,
    val defaultDuplex: Boolean = false,
    val defaultPrintQuality: Int = 5, // 3=Draft, 4=Normal, 5=Best
    val defaultScanDpi: Int = 600,
    val defaultScanColor: String = "COLOR",
    // Cached ink levels so UI shows last known supply status even when printer sleeps
    val cachedBlackInkLevel: Int = -1,
    val cachedColorInkLevel: Int = -1,
    val supplyUpdatedAt: Long = 0L
) {
    fun resolvedEwsUrl(): String {
        val preferHttps = !ewsUrl.trim().startsWith("http://", ignoreCase = true)
        return WifiNetworkHelper.normalizePrinterEwsUrl(
            rawUrl = ewsUrl.ifBlank { null },
            ipAddress = ipAddress,
            preferHttps = preferHttps
        )
    }
}

@Entity(tableName = "scanned_documents")
data class ScannedDocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val filePath: String,
    val pageCount: Int,
    val sizeBytes: Long,
    val ocrText: String = "",
    val hasOcrLayer: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "print_scan_jobs")
data class PrintScanJobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val printerName: String,
    val jobTitle: String,
    val jobType: String, // PRINT, SCAN, COPY, DIAGNOSTIC
    val status: String,  // RUNNING, COMPLETED, FAILED
    val statusDetail: String = "",
    val pageCount: Int = 1,
    val outputFilePath: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "shortcuts")
data class ShortcutEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val subtitle: String,
    val actionType: String, // BW_PDF, SCAN_SHARE, ID_CARD_2SIDE, QUICK_COPY, CUSTOM_SCAN
    val scanColorMode: String = "COLOR",
    val scanDpi: Int = 600,
    val autoShare: Boolean = false,
    val autoPrint: Boolean = false,
    val enableOcr: Boolean = true,
    val sortOrder: Int = 0
)

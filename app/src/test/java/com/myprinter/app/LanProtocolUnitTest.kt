package com.myprinter.app

import com.myprinter.app.data.SavedPrinterEntity
import com.myprinter.app.network.PrintJobRequest
import com.myprinter.app.network.ScanPaperSize
import com.myprinter.app.network.ScanSettings
import com.myprinter.app.network.WifiNetworkHelper
import com.myprinter.app.pdf.ProgressiveScanDecoder
import com.myprinter.app.viewmodel.PrintStudioUiState
import com.myprinter.app.viewmodel.ScanStudioUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanProtocolUnitTest {

    @Test
    fun lanHostValidation_acceptsPrivateSubnetsAndMdns_rejectsPublicDomains() {
        assertTrue(WifiNetworkHelper.isLanHost("192.168.1.45"))
        assertTrue(WifiNetworkHelper.isLanHost("10.0.0.12"))
        assertTrue(WifiNetworkHelper.isLanHost("172.20.5.9"))
        assertTrue(WifiNetworkHelper.isLanHost("169.254.10.22"))
        assertTrue(WifiNetworkHelper.isLanHost("HP1262EC.local"))
        assertFalse(WifiNetworkHelper.isLanHost("8.8.8.8"))
        assertFalse(WifiNetworkHelper.isLanHost("example.com"))
    }

    @Test
    fun progressiveJpegHeaderInspector_extractsDimensionsAndSosOffset() {
        // Minimal synthetic Baseline JPEG header: SOI + SOF0 (1654 x 2338) + SOS + scan data
        val sample = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), // SOI
            0xFF.toByte(), 0xC0.toByte(), 0x00, 0x0B, 0x08,
            0x09, 0x22, // height = 0x0922 = 2338
            0x06, 0x76, // width  = 0x0676 = 1654
            0x01, 0x01, 0x11, 0x00,
            0xFF.toByte(), 0xDA.toByte(), 0x00, 0x08, 0x01, 0x01, 0x00, 0x00, 0x3F, 0x00,
            0x5A, 0x7F, 0xFF.toByte() // entropy scan bytes ending with 0xFF
        )
        val info = ProgressiveScanDecoder.inspectJpegHeader(sample, sample.size)
        assertNotNull(info)
        assertEquals(1654, info!!.width)
        assertEquals(2338, info.height)
        assertEquals(25, info.sosDataOffset)

        val terminated = ProgressiveScanDecoder.buildTerminatedPartialJpeg(sample, sample.size)
        assertEquals(sample.size + 3, terminated.size)
        assertEquals(0x00, terminated[sample.size].toInt() and 0xFF)
        assertEquals(0xFF, terminated[sample.size + 1].toInt() and 0xFF)
        assertEquals(0xD9, terminated[sample.size + 2].toInt() and 0xFF)
    }

    @Test
    fun defaultPreferences_useA4BestQualityAnd600Dpi() {
        val printer = SavedPrinterEntity(
            modelName = "HP DeskJet 2700",
            discoveryName = "HP DeskJet 2700 series",
            ipAddress = "192.168.100.15"
        )
        assertEquals("iso_a4_210x297mm", printer.defaultPaperSize)
        assertEquals(5, printer.defaultPrintQuality)
        assertEquals(600, printer.defaultScanDpi)

        val scanSettings = ScanSettings()
        assertEquals(ScanPaperSize.A4, scanSettings.paperSize)
        assertEquals(600, scanSettings.dpi)

        val scanUi = ScanStudioUiState()
        assertEquals(ScanPaperSize.A4, scanUi.paperSize)
        assertEquals(600, scanUi.dpi)

        val printUi = PrintStudioUiState()
        assertEquals("iso_a4_210x297mm", printUi.mediaSize)
        assertEquals(5, printUi.quality)

        val jobReq = PrintJobRequest(jobName = "Test")
        assertEquals("iso_a4_210x297mm", jobReq.mediaSize)
        assertEquals(5, jobReq.quality)
        assertEquals(300, jobReq.dpi)
    }

    @Test
    fun printerEwsUrl_resolvesHttpsPerConnectedPrinterSettings() {
        val deskjet = SavedPrinterEntity(
            modelName = "HP DeskJet 2700",
            discoveryName = "HP DeskJet 2700 series",
            ipAddress = "192.168.100.15"
        )
        assertEquals("https://192.168.100.15/", deskjet.resolvedEwsUrl())

        val officePrinter = SavedPrinterEntity(
            modelName = "HP OfficeJet Pro",
            discoveryName = "OfficeJet",
            ipAddress = "10.0.0.48"
        )
        assertEquals("https://10.0.0.48/", officePrinter.resolvedEwsUrl())

        // Rewrites mDNS .local. IPP printer-more-info URLs to the connected printer's HTTPS IP
        assertEquals(
            "https://192.168.100.15/",
            WifiNetworkHelper.normalizePrinterEwsUrl("http://HP1262EC.local./#hId-pgAirPrint", "192.168.100.15")
        )

        // Updates host automatically when DHCP assigns a new IP to a saved printer
        assertEquals(
            "https://192.168.100.28:8443/ews",
            WifiNetworkHelper.normalizePrinterEwsUrl("https://192.168.100.15:8443/ews", "192.168.100.28")
        )
    }
}

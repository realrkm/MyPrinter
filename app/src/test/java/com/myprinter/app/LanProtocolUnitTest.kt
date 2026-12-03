package com.myprinter.app

import com.myprinter.app.data.SavedPrinterEntity
import com.myprinter.app.network.EsclScannerClient
import com.myprinter.app.network.PrintJobRequest
import com.myprinter.app.network.ScanPaperSize
import com.myprinter.app.network.ScanSettings
import com.myprinter.app.network.WifiNetworkHelper
import com.myprinter.app.pdf.HighResPdfWriter
import com.myprinter.app.pdf.PdfBox
import com.myprinter.app.pdf.PdfImagePlacement
import com.myprinter.app.pdf.PdfOcrLine
import com.myprinter.app.pdf.PdfSheetSpec
import com.myprinter.app.pdf.ProgressiveScanDecoder
import com.myprinter.app.viewmodel.PrintStudioUiState
import com.myprinter.app.viewmodel.ScanStudioUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.nio.file.Files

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

    @Test
    fun highResPdfWriter_embedsFull600Dpi8kJpegStreamWithoutDownsampling() {
        val tempDir = Files.createTempDirectory("myprinter_pdf_test").toFile()
        try {
            // Synthetic 600 DPI A4 RGB JPEG (4962 x 7014 = 34.80 MP, >8K UHD):
            // SOI + APP1 segment + SOF0 (height = 7014 = 0x1B66, width = 4962 = 0x1362, 3 components) + SOS + payload + EOI
            val jpegBytes = byteArrayOf(
                0xFF.toByte(), 0xD8.toByte(), // SOI
                0xFF.toByte(), 0xE1.toByte(), 0x00, 0x06, 0x45, 0x78, 0x69, 0x66, // APP1
                0xFF.toByte(), 0xC0.toByte(), 0x00, 0x11, 0x08,
                0x1B, 0x66, // height = 7014 px
                0x13, 0x62, // width  = 4962 px
                0x03, // 3 components -> /DeviceRGB
                0x01, 0x11, 0x00, 0x02, 0x11, 0x01, 0x03, 0x11, 0x01,
                0xFF.toByte(), 0xDA.toByte(), 0x00, 0x0C, 0x03, 0x01, 0x00, 0x02, 0x11, 0x03, 0x11, 0x00, 0x3F, 0x00,
                0x2A, 0x55, 0x7E, 0x19,
                0xFF.toByte(), 0xD9.toByte() // EOI
            )
            val jpegFile = java.io.File(tempDir, "scan_600dpi.jpg")
            jpegFile.writeBytes(jpegBytes)

            val meta = HighResPdfWriter.inspectJpegFile(jpegFile)
            assertNotNull(meta)
            assertEquals(4962, meta!!.width)
            assertEquals(7014, meta.height)
            assertEquals(3, meta.numComponents)
            assertEquals(7014, meta.orientedWidth(90))
            assertEquals(4962, meta.orientedHeight(90))

            // Verify lossless 90-degree rotation matrix maps [0,1]x[0,1] cleanly onto landscape A4 (842 x 595)
            val rot90Matrix = HighResPdfWriter.buildPdfImageMatrix(
                destTopDown = PdfBox(0f, 0f, 842f, 595f),
                pageHeightPt = 595f,
                rotationDegrees = 90
            )
            assertEquals(0f, rot90Matrix[0], 0.01f)
            assertEquals(-595f, rot90Matrix[1], 0.01f)
            assertEquals(842f, rot90Matrix[2], 0.01f)
            assertEquals(0f, rot90Matrix[3], 0.01f)
            assertEquals(0f, rot90Matrix[4], 0.01f)
            assertEquals(595f, rot90Matrix[5], 0.01f)

            val outPdf = java.io.File(tempDir, "output_8k.pdf")
            HighResPdfWriter.writePdf(
                outFile = outPdf,
                sheets = listOf(
                    PdfSheetSpec(
                        pageWidthPt = 595f,
                        pageHeightPt = 842f,
                        placements = listOf(
                            PdfImagePlacement(
                                jpegFile = jpegFile,
                                meta = meta,
                                destRectTopDown = PdfBox(0f, 0f, 595f, 842f),
                                rotationDegrees = 0,
                                ocrLines = listOf(PdfOcrLine("Invoice #1042 (Paid)", 48f, 120f, 12f))
                            )
                        )
                    )
                )
            )

            assertTrue(outPdf.exists() && outPdf.length() > jpegBytes.size)
            val pdfLatin1 = String(outPdf.readBytes(), StandardCharsets.ISO_8859_1)
            assertTrue(pdfLatin1.startsWith("%PDF-1.4\n"))
            assertTrue(pdfLatin1.contains("/Width 4962 /Height 7014 /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpegBytes.size}"))
            assertTrue(pdfLatin1.contains("3 Tr"))
            assertTrue(pdfLatin1.contains("(Invoice #1042 \\(Paid\\)) Tj"))
            assertTrue(pdfLatin1.trimEnd().endsWith("%%EOF"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun esclScanSettingsXml_includesHardwareIntentAndMinCompressionAt600Dpi() {
        val enhancedXml = EsclScannerClient.buildScanSettingsXml(
            source = "Platen",
            colorMode = "RGB24",
            dpi = 600,
            width300 = 2481,
            height300 = 3507,
            intent = "TextAndGraphic",
            compressionFactor = 1
        )
        assertTrue(enhancedXml.contains("<pwg:Intent>TextAndGraphic</pwg:Intent>"))
        assertTrue(enhancedXml.contains("<scan:XResolution>600</scan:XResolution>"))
        assertTrue(enhancedXml.contains("<scan:YResolution>600</scan:YResolution>"))
        assertTrue(enhancedXml.contains("<scan:CompressionFactor>1</scan:CompressionFactor>"))

        val fallbackXml = EsclScannerClient.buildScanSettingsXml(
            source = "Platen",
            colorMode = "RGB24",
            dpi = 600,
            width300 = 2481,
            height300 = 3507,
            intent = null,
            compressionFactor = null
        )
        assertFalse(fallbackXml.contains("Intent"))
        assertFalse(fallbackXml.contains("CompressionFactor"))
    }
}

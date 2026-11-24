package com.myprinter.app.network

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import kotlin.math.roundToInt

data class ScannerCapabilities(
    val baseUrl: String, // e.g. http://192.168.1.50:8080/eSCL
    val makeAndModel: String = "",
    val serialNumber: String = "",
    val hasPlaten: Boolean = true,
    val hasAdf: Boolean = false,
    val maxWidth300Dpi: Int = 2550,  // 8.5 in * 300
    val maxHeight300Dpi: Int = 3508, // 11.69 in * 300 (A4)
    val supportedResolutions: List<Int> = listOf(150, 300),
    val supportedColorModes: List<String> = listOf("RGB24", "Grayscale8"),
    val scannerState: String = "Idle"
)

enum class ScanSource(val esclValue: String, val label: String) {
    PLATEN("Platen", "Flatbed Glass"),
    ADF("Feeder", "Document Feeder (ADF)")
}

enum class ScanColorMode(val esclValue: String, val label: String) {
    COLOR("RGB24", "Color"),
    GRAYSCALE("Grayscale8", "Grayscale"),
    BLACK_AND_WHITE("BlackAndWhite1", "Black & White")
}

enum class ScanPaperSize(val label: String, val widthInches: Double, val heightInches: Double) {
    A4("A4 (210 × 297 mm)", 8.27, 11.69),
    LETTER("Letter (8.5 × 11 in)", 8.5, 11.0),
    LEGAL("Legal (8.5 × 14 in)", 8.5, 14.0),
    PHOTO_4X6("Photo (4 × 6 in)", 4.0, 6.0),
    ID_CARD("ID Card Area", 4.0, 3.0)
}

data class ScanSettings(
    val source: ScanSource = ScanSource.PLATEN,
    val colorMode: ScanColorMode = ScanColorMode.COLOR,
    val dpi: Int = 300,
    val paperSize: ScanPaperSize = ScanPaperSize.A4
)

sealed class ScanOutcome {
    data class Success(val bitmap: Bitmap) : ScanOutcome()
    data class Error(val message: String) : ScanOutcome()
}

/**
 * Mopria eSCL / Apple AirScan REST/XML Scanner Client (/eSCL/ endpoints).
 * Works directly over LAN Wi-Fi with HP DeskJet 2700 series and modern all-in-one printers.
 */
class EsclScannerClient(private val context: Context) {

    fun discoverScannerEndpoint(
        host: String,
        preferredPort: Int? = null,
        preferredPath: String? = null
    ): ScannerCapabilities? {
        val cleanRoot = (preferredPath ?: "eSCL").trim('/')
        val candidates = buildList {
            if (preferredPort != null && preferredPort > 0) {
                val scheme = if (preferredPort == 443) "https" else "http"
                add("$scheme://$host:$preferredPort/$cleanRoot")
            }
            add("http://$host:8080/eSCL")
            add("http://$host:80/eSCL")
            add("https://$host:443/eSCL")
        }.distinct()

        val client = WifiNetworkHelper.createLanHttpClient(context, connectTimeoutMs = 3_000L, readTimeoutMs = 6_000L)
        for (baseUrl in candidates) {
            try {
                val req = Request.Builder()
                    .url("$baseUrl/ScannerCapabilities")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val xml = resp.body?.string().orEmpty()
                        if (xml.contains("ScannerCapabilities", ignoreCase = true)) {
                            val state = fetchScannerState(client, baseUrl)
                            return parseCapabilities(baseUrl, xml, state)
                        }
                    }
                }
            } catch (_: Exception) {
                // Try next port/scheme candidate
            }
        }
        return null
    }

    private fun fetchScannerState(client: okhttp3.OkHttpClient, baseUrl: String): String {
        return try {
            val req = Request.Builder().url("$baseUrl/ScannerStatus").get().build()
            client.newCall(req).execute().use { resp ->
                val xml = resp.body?.string().orEmpty()
                parseSingleTag(xml, "State") ?: "Idle"
            }
        } catch (_: Exception) {
            "Idle"
        }
    }

    fun scanSinglePage(
        capabilities: ScannerCapabilities,
        settings: ScanSettings
    ): ScanOutcome {
        val client = WifiNetworkHelper.createLanHttpClient(context, connectTimeoutMs = 8_000L, readTimeoutMs = 90_000L)

        // Choose supported DPI & color mode closest to user request
        val actualDpi = capabilities.supportedResolutions
            .minByOrNull { kotlin.math.abs(it - settings.dpi) } ?: settings.dpi
        val requestedColor = settings.colorMode.esclValue
        val actualColor = when {
            capabilities.supportedColorModes.isEmpty() -> requestedColor
            capabilities.supportedColorModes.any { it.equals(requestedColor, true) } -> requestedColor
            requestedColor == "BlackAndWhite1" && capabilities.supportedColorModes.any { it.equals("Grayscale8", true) } -> "Grayscale8"
            else -> capabilities.supportedColorModes.first()
        }

        // eSCL coordinates are in 1/300th of an inch (ThreeHundredthsOfInches)
        val widthUnits = ((settings.paperSize.widthInches * 300.0).roundToInt())
            .coerceAtMost(capabilities.maxWidth300Dpi)
        val heightUnits = ((settings.paperSize.heightInches * 300.0).roundToInt())
            .coerceAtMost(capabilities.maxHeight300Dpi)

        val sourceVal = if (settings.source == ScanSource.ADF && capabilities.hasAdf) "Feeder" else "Platen"
        val xmlPayload = buildScanSettingsXml(
            source = sourceVal,
            colorMode = actualColor,
            dpi = actualDpi,
            width300 = widthUnits,
            height300 = heightUnits
        )

        val createJobReq = Request.Builder()
            .url("${capabilities.baseUrl}/ScanJobs")
            .post(xmlPayload.toRequestBody("text/xml; charset=utf-8".toMediaType()))
            .build()

        var jobUrl: String? = null
        return try {
            client.newCall(createJobReq).execute().use { resp ->
                if (resp.code != 201 && !resp.isSuccessful) {
                    val reason = when (resp.code) {
                        409 -> "Scanner is currently busy or warming up. Please try again in a few seconds."
                        503 -> "Scanner unavailable or cover/feeder needs attention."
                        else -> "Scanner rejected scan request (HTTP ${resp.code})."
                    }
                    return ScanOutcome.Error(reason)
                }
                val loc = resp.header("Location")
                    ?: return ScanOutcome.Error("Scanner accepted job but returned no Location header.")
                jobUrl = resolveJobLocation(capabilities.baseUrl, loc)
            }

            val resolvedJobUrl = jobUrl!!
            val nextDocUrl = "${resolvedJobUrl.trimEnd('/')}/NextDocument"

            // Poll / download NextDocument (some scanners take a couple seconds before streaming)
            var lastError = "Failed to retrieve scanned image."
            var keepPolling = true
            var attempt = 1
            while (attempt <= 4 && keepPolling) {
                val docReq = Request.Builder().url(nextDocUrl).get().build()
                client.newCall(docReq).execute().use { docResp ->
                    if (docResp.isSuccessful) {
                        val bytes = docResp.body?.bytes()
                        if (bytes != null && bytes.isNotEmpty()) {
                            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            cleanupJobQuietly(client, resolvedJobUrl)
                            if (bmp != null) {
                                return ScanOutcome.Success(bmp)
                            } else {
                                lastError = "Scanner returned non-image document format."
                                keepPolling = false
                            }
                        }
                    } else if (docResp.code == 503) {
                        Thread.sleep(1_200L)
                        lastError = "Scanner still scanning page..."
                    } else {
                        lastError = "Failed reading scanned page (HTTP ${docResp.code})."
                        keepPolling = false
                    }
                }
                attempt++
            }
            cleanupJobQuietly(client, resolvedJobUrl)
            ScanOutcome.Error(lastError)
        } catch (e: Exception) {
            jobUrl?.let { cleanupJobQuietly(client, it) }
            ScanOutcome.Error("Scanner connection interrupted: ${e.localizedMessage ?: "timeout"}")
        }
    }

    private fun resolveJobLocation(baseUrl: String, locationHeader: String): String {
        if (locationHeader.startsWith("http://") || locationHeader.startsWith("https://")) {
            // Rewrite host/scheme to match our working baseUrl in case printer returns `.local` hostname
            val baseUri = java.net.URI(baseUrl)
            return try {
                val locUri = java.net.URI(locationHeader)
                val portPart = if (baseUri.port > 0) ":${baseUri.port}" else ""
                "${baseUri.scheme}://${baseUri.host}$portPart${locUri.rawPath}"
            } catch (_: Exception) {
                locationHeader
            }
        }
        val baseUri = java.net.URI(baseUrl)
        val portPart = if (baseUri.port > 0) ":${baseUri.port}" else ""
        val path = if (locationHeader.startsWith("/")) locationHeader else "/$locationHeader"
        return "${baseUri.scheme}://${baseUri.host}$portPart$path"
    }

    private fun cleanupJobQuietly(client: okhttp3.OkHttpClient, jobUrl: String) {
        try {
            val del = Request.Builder().url(jobUrl).delete().build()
            client.newCall(del).execute().close()
        } catch (_: Exception) {
        }
    }

    private fun buildScanSettingsXml(
        source: String,
        colorMode: String,
        dpi: Int,
        width300: Int,
        height300: Int
    ): String = """
        <?xml version="1.0" encoding="UTF-8"?>
        <scan:ScanSettings xmlns:pwg="http://www.pwg.org/schemas/2010/12/sm" xmlns:scan="http://schemas.hp.com/imaging/escl/2011/05/03">
            <pwg:Version>2.0</pwg:Version>
            <pwg:ScanRegions>
                <pwg:ScanRegion>
                    <pwg:ContentRegionUnits>escl:ThreeHundredthsOfInches</pwg:ContentRegionUnits>
                    <pwg:XOffset>0</pwg:XOffset>
                    <pwg:YOffset>0</pwg:YOffset>
                    <pwg:Width>$width300</pwg:Width>
                    <pwg:Height>$height300</pwg:Height>
                </pwg:ScanRegion>
            </pwg:ScanRegions>
            <pwg:InputSource>$source</pwg:InputSource>
            <pwg:DocumentFormat>image/jpeg</pwg:DocumentFormat>
            <scan:DocumentFormatExt>image/jpeg</scan:DocumentFormatExt>
            <scan:ColorMode>$colorMode</scan:ColorMode>
            <scan:XResolution>$dpi</scan:XResolution>
            <scan:YResolution>$dpi</scan:YResolution>
        </scan:ScanSettings>
    """.trimIndent()

    private fun parseCapabilities(baseUrl: String, xml: String, state: String): ScannerCapabilities {
        var makeModel = ""
        var serial = ""
        var hasPlaten = false
        var hasAdf = false
        var maxWidth = 2550
        var maxHeight = 3508
        val resolutions = mutableSetOf<Int>()
        val colorModes = mutableSetOf<String>()

        try {
            val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))
            var event = parser.eventType
            var currentTag = ""
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        currentTag = parser.name ?: ""
                        if (currentTag.equals("Platen", true)) hasPlaten = true
                        if (currentTag.equals("Adf", true)) hasAdf = true
                    }
                    XmlPullParser.TEXT -> {
                        val txt = parser.text?.trim().orEmpty()
                        if (txt.isNotEmpty()) {
                            when {
                                currentTag.equals("MakeAndModel", true) && makeModel.isEmpty() -> makeModel = txt
                                currentTag.equals("SerialNumber", true) && serial.isEmpty() -> serial = txt
                                currentTag.equals("MaxWidth", true) -> txt.toIntOrNull()?.let { maxWidth = maxOf(maxWidth, it) }
                                currentTag.equals("MaxHeight", true) -> txt.toIntOrNull()?.let { maxHeight = maxOf(maxHeight, it) }
                                currentTag.equals("XResolution", true) -> txt.toIntOrNull()?.let { resolutions.add(it) }
                                currentTag.equals("ColorMode", true) -> colorModes.add(txt)
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> currentTag = ""
                }
                event = parser.next()
            }
        } catch (_: Exception) {
        }

        return ScannerCapabilities(
            baseUrl = baseUrl,
            makeAndModel = makeModel,
            serialNumber = serial,
            hasPlaten = hasPlaten || !hasAdf,
            hasAdf = hasAdf,
            maxWidth300Dpi = maxWidth,
            maxHeight300Dpi = maxHeight,
            supportedResolutions = resolutions.sorted().ifEmpty { listOf(150, 300) },
            supportedColorModes = colorModes.toList().ifEmpty { listOf("RGB24", "Grayscale8") },
            scannerState = state
        )
    }

    private fun parseSingleTag(xml: String, localName: String): String? {
        return try {
            val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))
            var event = parser.eventType
            var match = false
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name.equals(localName, true)) {
                    match = true
                } else if (event == XmlPullParser.TEXT && match) {
                    val v = parser.text?.trim()
                    if (!v.isNullOrEmpty()) return v
                } else if (event == XmlPullParser.END_TAG) {
                    match = false
                }
                event = parser.next()
            }
            null
        } catch (_: Exception) {
            null
        }
    }
}

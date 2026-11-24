package com.myprinter.app.network

import android.content.Context
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.FileOutputStream
import java.io.StringReader
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

data class ScannerCapabilities(
    val baseUrl: String, // e.g. http://192.168.1.50:80/eSCL
    val makeAndModel: String = "",
    val serialNumber: String = "",
    val hasPlaten: Boolean = true,
    val hasAdf: Boolean = false,
    val maxWidth300Dpi: Int = 2550,  // 8.5 in * 300
    val maxHeight300Dpi: Int = 3508, // 11.69 in * 300 (A4)
    val supportedResolutions: List<Int> = listOf(150, 200, 300),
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
    val dpi: Int = 150,
    val paperSize: ScanPaperSize = ScanPaperSize.A4
)

sealed class ScanOutcome {
    data class Success(val imageFile: File) : ScanOutcome()
    data class Error(val message: String) : ScanOutcome()
}

/**
 * High-speed Mopria eSCL / Apple AirScan REST/XML Scanner Client (/eSCL/ endpoints).
 * Optimizations matching HP Smart:
 * 1. Parallel port probing (:80, :8080, :443) with in-memory capability caching (0 ms repeat lookup).
 * 2. Shared HTTP keep-alive socket pool.
 * 3. Zero-copy HTTP-to-disk JPEG streaming (no 35 MB RAM Bitmap decode/re-encode overhead).
 */
class EsclScannerClient(private val context: Context) {

    companion object {
        private val capabilityCache = ConcurrentHashMap<String, ScannerCapabilities>()
    }

    fun getCachedCapabilities(host: String): ScannerCapabilities? = capabilityCache[host]

    suspend fun discoverScannerEndpoint(
        host: String,
        preferredPort: Int? = null,
        preferredPath: String? = null,
        forceRefresh: Boolean = false
    ): ScannerCapabilities? = withContext(Dispatchers.IO) {
        if (!forceRefresh) {
            capabilityCache[host]?.let { return@withContext it }
        }

        val cleanRoot = (preferredPath ?: "eSCL").trim('/')
        // Prioritize port 80 first (HP DeskJet / OfficeJet primary eSCL port), raced in parallel with 8080 & 443
        val candidates = buildList {
            if (preferredPort != null && preferredPort > 0) {
                val scheme = if (preferredPort == 443) "https" else "http"
                add("$scheme://$host:$preferredPort/$cleanRoot")
            }
            add("http://$host:80/eSCL")
            add("http://$host:8080/eSCL")
            add("https://$host:443/eSCL")
        }.distinct()

        val client = WifiNetworkHelper.createLanHttpClient(context, connectTimeoutMs = 1_400L, readTimeoutMs = 2_800L)

        val winner = coroutineScope {
            val jobs = candidates.map { baseUrl ->
                async {
                    try {
                        val req = Request.Builder()
                            .url("$baseUrl/ScannerCapabilities")
                            .get()
                            .build()
                        client.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful) {
                                val xml = resp.body?.string().orEmpty()
                                if (xml.contains("ScannerCapabilities", ignoreCase = true)) {
                                    parseCapabilities(baseUrl, xml, "Idle")
                                } else null
                            } else null
                        }
                    } catch (_: Exception) {
                        null
                    }
                }
            }
            var found: ScannerCapabilities? = null
            for (job in jobs) {
                val res = job.await()
                if (res != null && found == null) {
                    found = res
                    jobs.forEach { if (it.isActive) it.cancel() }
                }
            }
            found
        }

        if (winner != null) {
            capabilityCache[host] = winner
        }
        winner
    }

    /**
     * Streams the scanned JPEG directly from the printer's /NextDocument HTTP socket to [destFile]
     * without decoding or re-compressing pixels in memory.
     */
    fun scanSinglePageToFile(
        capabilities: ScannerCapabilities,
        settings: ScanSettings,
        destFile: File
    ): ScanOutcome {
        val client = WifiNetworkHelper.createLanHttpClient(context, connectTimeoutMs = 4_000L, readTimeoutMs = 75_000L)

        val actualDpi = capabilities.supportedResolutions
            .minByOrNull { kotlin.math.abs(it - settings.dpi) } ?: settings.dpi
        val requestedColor = settings.colorMode.esclValue
        val actualColor = when {
            capabilities.supportedColorModes.isEmpty() -> requestedColor
            capabilities.supportedColorModes.any { it.equals(requestedColor, true) } -> requestedColor
            requestedColor == "BlackAndWhite1" && capabilities.supportedColorModes.any { it.equals("Grayscale8", true) } -> "Grayscale8"
            else -> capabilities.supportedColorModes.first()
        }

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
                        409 -> "Scanner is busy or finishing previous job. Try again in a moment."
                        503 -> "Scanner unavailable — check scanner lid or paper feeder."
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

            // Fast polling loop (300 ms backoff on 503 warm-up) + direct 64 KB buffered file stream
            var lastError = "Failed to retrieve scanned image."
            var keepPolling = true
            var attempt = 1
            while (attempt <= 10 && keepPolling) {
                val docReq = Request.Builder().url(nextDocUrl).get().build()
                var savedOk = false
                client.newCall(docReq).execute().use { docResp ->
                    if (docResp.isSuccessful) {
                        val body = docResp.body
                        if (body != null) {
                            body.byteStream().use { input ->
                                FileOutputStream(destFile).use { fos ->
                                    input.copyTo(fos, bufferSize = 64 * 1024)
                                }
                            }
                            if (destFile.length() > 128L && isValidImageFile(destFile)) {
                                savedOk = true
                                keepPolling = false
                            } else {
                                destFile.delete()
                                lastError = "Scanner returned an unsupported document stream."
                                keepPolling = false
                            }
                        }
                    } else if (docResp.code == 503) {
                        Thread.sleep(300L)
                        lastError = "Scanner warming up..."
                    } else {
                        lastError = "Failed reading scanned page (HTTP ${docResp.code})."
                        keepPolling = false
                    }
                }
                if (savedOk) {
                    cleanupJobQuietly(client, resolvedJobUrl)
                    return ScanOutcome.Success(destFile)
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

    private fun isValidImageFile(file: File): Boolean {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        return opts.outWidth > 0 && opts.outHeight > 0
    }

    private fun resolveJobLocation(baseUrl: String, locationHeader: String): String {
        if (locationHeader.startsWith("http://") || locationHeader.startsWith("https://")) {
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
            supportedResolutions = resolutions.sorted().ifEmpty { listOf(150, 200, 300) },
            supportedColorModes = colorModes.toList().ifEmpty { listOf("RGB24", "Grayscale8") },
            scannerState = state
        )
    }
}

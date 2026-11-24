package com.myprinter.app.network

import android.content.Context
import android.graphics.BitmapFactory
import com.myprinter.app.pdf.LiveScanFrame
import com.myprinter.app.pdf.ProgressiveScanDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.StringReader
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

data class ScannerCapabilities(
    val baseUrl: String, // e.g. http://192.168.1.50:80/eSCL
    val makeAndModel: String = "",
    val serialNumber: String = "",
    val hasPlaten: Boolean = true,
    val hasAdf: Boolean = false,
    val maxWidth300Dpi: Int = 2550,  // 8.5 in * 300
    val maxHeight300Dpi: Int = 3508, // 11.69 in * 300 (A4)
    val supportedResolutions: List<Int> = listOf(150, 200, 300, 600),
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
    val dpi: Int = 600,
    val paperSize: ScanPaperSize = ScanPaperSize.A4
)

sealed class ScanOutcome {
    data class Success(val imageFile: File) : ScanOutcome()
    data class Error(val message: String) : ScanOutcome()
}

/**
 * High-speed Mopria eSCL / Apple AirScan REST/XML Scanner Client (/eSCL/ endpoints)
 * with real-time progressive flatbed scan preview and mid-scan cancellation.
 */
class EsclScannerClient(private val context: Context) {

    companion object {
        private val capabilityCache = ConcurrentHashMap<String, ScannerCapabilities>()
        private const val MAX_PREVIEW_BUFFER_BYTES = 24 * 1024 * 1024 // 24 MB cap
    }

    @Volatile
    private var activeDocumentCall: okhttp3.Call? = null

    @Volatile
    private var activeScanJobUrl: String? = null

    private val cancelRequested = AtomicBoolean(false)

    fun getCachedCapabilities(host: String): ScannerCapabilities? = capabilityCache[host]

    /**
     * Immediately aborts an in-flight /NextDocument stream and sends DELETE to the printer's
     * eSCL job URL so the physical scanner carriage stops and returns home.
     */
    fun cancelActiveScan() {
        cancelRequested.set(true)
        runCatching { activeDocumentCall?.cancel() }
        val jobUrl = activeScanJobUrl
        if (!jobUrl.isNullOrBlank()) {
            Thread {
                val client = WifiNetworkHelper.createLanHttpClient(context, connectTimeoutMs = 2_000L, readTimeoutMs = 4_000L)
                cleanupJobQuietly(client, jobUrl)
            }.start()
        }
    }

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
     * while concurrently decoding progressive top-to-bottom strips via [onProgress] so the user
     * watches the flatbed scan appear continuously in real time.
     */
    suspend fun scanSinglePageToFile(
        capabilities: ScannerCapabilities,
        settings: ScanSettings,
        destFile: File,
        onProgress: (LiveScanFrame) -> Unit = {}
    ): ScanOutcome = withContext(Dispatchers.IO) {
        cancelRequested.set(false)
        val defaultAspect = (settings.paperSize.widthInches / settings.paperSize.heightInches).toFloat()
        onProgress(
            LiveScanFrame(
                stripBitmap = null,
                progressFraction = 0.01f,
                pageAspectRatio = defaultAspect,
                bytesReceived = 0L,
                statusMessage = "Warming up scanner lamp..."
            )
        )

        val client = WifiNetworkHelper.createLanHttpClient(context, connectTimeoutMs = 4_000L, readTimeoutMs = 120_000L)

        val actualDpi = capabilities.supportedResolutions
            .minByOrNull { kotlin.math.abs(it - settings.dpi) } ?: settings.dpi

        // On HP DeskJet & Mopria scanners, 1-bit K1 only supports Raw streams, whereas Grayscale8
        // streams standard baseline JPEG that we progressively render with high-contrast B&W filtering.
        val requestedColor = settings.colorMode.esclValue
        val actualColor = when {
            requestedColor == "BlackAndWhite1" &&
                (capabilities.supportedColorModes.isEmpty() || capabilities.supportedColorModes.any { it.equals("Grayscale8", true) }) ->
                "Grayscale8"
            capabilities.supportedColorModes.isEmpty() -> requestedColor
            capabilities.supportedColorModes.any { it.equals(requestedColor, true) } -> requestedColor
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
        try {
            val initCall = client.newCall(createJobReq)
            activeDocumentCall = initCall
            var initError: ScanOutcome.Error? = null
            initCall.execute().use { resp ->
                if (resp.code != 201 && !resp.isSuccessful) {
                    val reason = when (resp.code) {
                        409 -> "Scanner is busy or finishing previous job. Try again in a moment."
                        503 -> "Scanner unavailable — check scanner lid or paper feeder."
                        else -> "Scanner rejected scan request (HTTP ${resp.code})."
                    }
                    initError = ScanOutcome.Error(reason)
                } else {
                    val loc = resp.header("Location")
                    if (loc == null) {
                        initError = ScanOutcome.Error("Scanner accepted job but returned no Location header.")
                    } else {
                        jobUrl = resolveJobLocation(capabilities.baseUrl, loc)
                    }
                }
            }
            if (initError != null) return@withContext initError!!

            val resolvedJobUrl = jobUrl!!
            activeScanJobUrl = resolvedJobUrl
            val nextDocUrl = "${resolvedJobUrl.trimEnd('/')}/NextDocument"

            var lastError = "Failed to retrieve scanned image."
            var keepPolling = true
            var attempt = 1

            while (attempt <= 12 && keepPolling && !cancelRequested.get()) {
                val docReq = Request.Builder().url(nextDocUrl).get().build()
                val docCall = client.newCall(docReq)
                activeDocumentCall = docCall
                var savedOk = false

                docCall.execute().use { docResp ->
                    if (docResp.isSuccessful) {
                        val body = docResp.body
                        if (body != null) {
                            streamBodyWithProgressivePreview(
                                inputStream = body.byteStream(),
                                destFile = destFile,
                                defaultAspect = defaultAspect,
                                applyBwFilter = settings.colorMode == ScanColorMode.BLACK_AND_WHITE,
                                onProgress = onProgress
                            )
                            if (!cancelRequested.get() && destFile.length() > 128L && isValidImageFile(destFile)) {
                                savedOk = true
                                keepPolling = false
                            } else {
                                destFile.delete()
                                lastError = if (cancelRequested.get()) "Scan canceled"
                                else "Scanner returned an unsupported document stream."
                                keepPolling = false
                            }
                        }
                    } else if (docResp.code == 503) {
                        onProgress(
                            LiveScanFrame(
                                stripBitmap = null,
                                progressFraction = 0.02f,
                                pageAspectRatio = defaultAspect,
                                bytesReceived = 0L,
                                statusMessage = "Calibrating flatbed lamp..."
                            )
                        )
                        delay(280L)
                        lastError = "Scanner warming up..."
                    } else {
                        lastError = "Failed reading scanned page (HTTP ${docResp.code})."
                        keepPolling = false
                    }
                }

                if (savedOk) {
                    cleanupJobQuietly(client, resolvedJobUrl)
                    return@withContext ScanOutcome.Success(destFile)
                }
                attempt++
            }

            cleanupJobQuietly(client, resolvedJobUrl)
            if (cancelRequested.get()) {
                destFile.delete()
                ScanOutcome.Error("Scan canceled")
            } else {
                ScanOutcome.Error(lastError)
            }
        } catch (e: Exception) {
            jobUrl?.let { cleanupJobQuietly(client, it) }
            destFile.delete()
            if (cancelRequested.get()) {
                ScanOutcome.Error("Scan canceled")
            } else {
                ScanOutcome.Error("Scanner connection interrupted: ${e.localizedMessage ?: "timeout"}")
            }
        } finally {
            activeDocumentCall = null
            activeScanJobUrl = null
        }
    }

    /**
     * Reads 8 KB chunks from the scanner's HTTP stream straight into [destFile] with zero blocking
     * while a companion coroutine decodes progressive JPEG scanlines every ~110 ms.
     */
    private suspend fun streamBodyWithProgressivePreview(
        inputStream: java.io.InputStream,
        destFile: File,
        defaultAspect: Float,
        applyBwFilter: Boolean,
        onProgress: (LiveScanFrame) -> Unit
    ) = coroutineScope {
        val bufferLock = Any()
        val liveBuffer = ByteArrayOutputStream(512 * 1024)
        val streamFinished = AtomicBoolean(false)

        val previewJob = launch(Dispatchers.Default) {
            var lastDecodedSize = 0
            var highestFraction = 0.02f

            while (isActive && !streamFinished.get() && !cancelRequested.get()) {
                delay(110L)
                val snapshot: ByteArray? = synchronized(bufferLock) {
                    val curSize = liveBuffer.size()
                    if (curSize >= lastDecodedSize + 2048 && curSize <= MAX_PREVIEW_BUFFER_BYTES) {
                        lastDecodedSize = curSize
                        liveBuffer.toByteArray()
                    } else {
                        null
                    }
                }

                if (snapshot != null) {
                    val frame = ProgressiveScanDecoder.decodePartialPreview(
                        prefixBytes = snapshot,
                        length = snapshot.size,
                        previousFraction = highestFraction,
                        applyBwFilter = applyBwFilter
                    )
                    if (frame != null) {
                        highestFraction = frame.progressFraction
                        onProgress(frame)
                    }
                }
            }
        }

        try {
            inputStream.use { input ->
                FileOutputStream(destFile).use { fos ->
                    val chunk = ByteArray(8 * 1024)
                    while (!cancelRequested.get()) {
                        val read = input.read(chunk)
                        if (read <= 0) break
                        fos.write(chunk, 0, read)
                        synchronized(bufferLock) {
                            if (liveBuffer.size() + read <= MAX_PREVIEW_BUFFER_BYTES) {
                                liveBuffer.write(chunk, 0, read)
                            }
                        }
                    }
                    fos.flush()
                }
            }
        } finally {
            streamFinished.set(true)
            previewJob.cancel()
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
            supportedResolutions = resolutions.sorted().ifEmpty { listOf(150, 200, 300, 600) },
            supportedColorModes = colorModes.toList().ifEmpty { listOf("RGB24", "Grayscale8") },
            scannerState = state
        )
    }
}

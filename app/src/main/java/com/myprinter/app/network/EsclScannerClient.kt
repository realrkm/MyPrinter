package com.myprinter.app.network

import android.content.Context
import android.graphics.BitmapFactory
import com.myprinter.app.pdf.LiveScanFrame
import com.myprinter.app.pdf.ProgressiveScanDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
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
import java.io.BufferedOutputStream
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
    val supportedIntents: List<String> = emptyList(),
    val minCompressionFactor: Int? = null,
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
    data class Success(val imageFile: File, val additionalFiles: List<File> = emptyList()) : ScanOutcome() {
        val allFiles: List<File> get() = listOf(imageFile) + additionalFiles
    }
    data class Error(val message: String) : ScanOutcome()
}

/**
 * Append-only growable byte buffer that exposes zero-copy immutable prefix snapshots `(array, length)`
 * so progressive preview decoding never copies multi-megabyte scan buffers on every frame tick.
 */
private class ProgressiveByteAccumulator(
    initialCapacity: Int = 1024 * 1024,
    private val maxCapacity: Int = 36 * 1024 * 1024
) {
    private var buf = ByteArray(initialCapacity)
    var size: Int = 0
        private set

    fun append(src: ByteArray, offset: Int, len: Int) {
        if (len <= 0 || size >= maxCapacity) return
        val writable = len.coerceAtMost(maxCapacity - size)
        if (writable <= 0) return
        val needed = size + writable
        if (needed > buf.size) {
            var newCap = buf.size
            while (newCap < needed && newCap < maxCapacity) {
                newCap = (newCap * 2).coerceAtMost(maxCapacity)
            }
            val grown = ByteArray(maxOf(newCap, needed))
            System.arraycopy(buf, 0, grown, 0, size)
            buf = grown
        }
        System.arraycopy(src, offset, buf, size, writable)
        size += writable
    }

    fun snapshot(): Pair<ByteArray, Int> = buf to size
}

/**
 * High-speed Mopria eSCL / Apple AirScan REST/XML Scanner Client (/eSCL/ endpoints)
 * with true first-response endpoint racing, hardware quality negotiation, zero-copy progressive
 * flatbed scan preview, continuous multi-page ADF streaming, and mid-scan cancellation.
 */
class EsclScannerClient(private val context: Context) {

    companion object {
        private val capabilityCache = ConcurrentHashMap<String, ScannerCapabilities>()
        private const val SOCKET_CHUNK_BYTES = 32 * 1024
        private const val DISK_BUFFER_BYTES = 64 * 1024

        internal fun buildScanSettingsXml(
            source: String,
            colorMode: String,
            dpi: Int,
            width300: Int,
            height300: Int,
            intent: String? = null,
            compressionFactor: Int? = null
        ): String = buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("""<scan:ScanSettings xmlns:pwg="http://www.pwg.org/schemas/2010/12/sm" xmlns:scan="http://schemas.hp.com/imaging/escl/2011/05/03">""")
            appendLine("""    <pwg:Version>2.0</pwg:Version>""")
            if (!intent.isNullOrBlank()) {
                appendLine("""    <pwg:Intent>$intent</pwg:Intent>""")
            }
            appendLine("""    <pwg:ScanRegions>""")
            appendLine("""        <pwg:ScanRegion>""")
            appendLine("""            <pwg:ContentRegionUnits>escl:ThreeHundredthsOfInches</pwg:ContentRegionUnits>""")
            appendLine("""            <pwg:XOffset>0</pwg:XOffset>""")
            appendLine("""            <pwg:YOffset>0</pwg:YOffset>""")
            appendLine("""            <pwg:Width>$width300</pwg:Width>""")
            appendLine("""            <pwg:Height>$height300</pwg:Height>""")
            appendLine("""        </pwg:ScanRegion>""")
            appendLine("""    </pwg:ScanRegions>""")
            appendLine("""    <pwg:InputSource>$source</pwg:InputSource>""")
            appendLine("""    <pwg:DocumentFormat>image/jpeg</pwg:DocumentFormat>""")
            appendLine("""    <scan:DocumentFormatExt>image/jpeg</scan:DocumentFormatExt>""")
            appendLine("""    <scan:ColorMode>$colorMode</scan:ColorMode>""")
            appendLine("""    <scan:XResolution>$dpi</scan:XResolution>""")
            appendLine("""    <scan:YResolution>$dpi</scan:YResolution>""")
            if (compressionFactor != null) {
                appendLine("""    <scan:CompressionFactor>$compressionFactor</scan:CompressionFactor>""")
            }
            append("""</scan:ScanSettings>""")
        }

        internal fun parseCapabilitiesXml(
            baseUrl: String,
            xml: String,
            state: String = "Idle"
        ): ScannerCapabilities {
            var makeModel = ""
            var serial = ""
            var hasPlaten = false
            var hasAdf = false
            var maxWidth = 2550
            var maxHeight = 3508
            val resolutions = mutableSetOf<Int>()
            val colorModes = mutableSetOf<String>()
            val intents = mutableSetOf<String>()
            var minCompression: Int? = null

            try {
                val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
                val parser = factory.newPullParser()
                parser.setInput(StringReader(xml))
                var event = parser.eventType
                val tagStack = ArrayDeque<String>()

                while (event != XmlPullParser.END_DOCUMENT) {
                    when (event) {
                        XmlPullParser.START_TAG -> {
                            val name = parser.name ?: ""
                            tagStack.addLast(name)
                            if (name.equals("Platen", true)) hasPlaten = true
                            if (name.equals("Adf", true)) hasAdf = true
                        }
                        XmlPullParser.TEXT -> {
                            val txt = parser.text?.trim().orEmpty()
                            val currentTag = tagStack.lastOrNull().orEmpty()
                            if (txt.isNotEmpty() && currentTag.isNotEmpty()) {
                                val inCompSupport = tagStack.any { it.equals("CompressionFactorSupport", true) }
                                val inXResRange = tagStack.any { it.equals("XResolutionRange", true) }
                                when {
                                    currentTag.equals("MakeAndModel", true) && makeModel.isEmpty() -> makeModel = txt
                                    currentTag.equals("SerialNumber", true) && serial.isEmpty() -> serial = txt
                                    currentTag.equals("MaxWidth", true) -> txt.toIntOrNull()?.let { maxWidth = maxOf(maxWidth, it) }
                                    currentTag.equals("MaxHeight", true) -> txt.toIntOrNull()?.let { maxHeight = maxOf(maxHeight, it) }
                                    currentTag.equals("XResolution", true) || currentTag.equals("MaxOpticalXResolution", true) ->
                                        txt.toIntOrNull()?.let { resolutions.add(it) }
                                    inXResRange && currentTag.equals("Max", true) -> {
                                        txt.toIntOrNull()?.let { maxDpi ->
                                            listOf(150, 200, 300, 600, 1200).filter { it <= maxDpi }.forEach { resolutions.add(it) }
                                        }
                                    }
                                    currentTag.equals("ColorMode", true) -> colorModes.add(txt)
                                    currentTag.equals("Intent", true) -> intents.add(txt)
                                    inCompSupport && currentTag.equals("Min", true) -> {
                                        txt.toIntOrNull()?.coerceAtLeast(0)?.let { v ->
                                            minCompression = minCompression?.let { minOf(it, v) } ?: v
                                        }
                                    }
                                }
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            if (tagStack.isNotEmpty()) tagStack.removeLast()
                        }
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
                supportedIntents = intents.toList(),
                minCompressionFactor = minCompression,
                scannerState = state
            )
        }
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
            val resultChannel = Channel<ScannerCapabilities?>(candidates.size)
            val jobs = candidates.map { baseUrl ->
                launch {
                    val parsed = try {
                        val req = Request.Builder()
                            .url("$baseUrl/ScannerCapabilities")
                            .get()
                            .build()
                        client.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful) {
                                val xml = resp.body?.string().orEmpty()
                                if (xml.contains("ScannerCapabilities", ignoreCase = true)) {
                                    parseCapabilitiesXml(baseUrl, xml, "Idle")
                                } else null
                            } else null
                        }
                    } catch (_: Exception) {
                        null
                    }
                    resultChannel.send(parsed)
                }
            }

            var found: ScannerCapabilities? = null
            var received = 0
            while (received < candidates.size && found == null) {
                val res = resultChannel.receive()
                received++
                if (res != null) {
                    found = res
                    jobs.forEach { if (it.isActive) it.cancel() }
                }
            }
            resultChannel.close()
            found
        }

        if (winner != null) {
            capabilityCache[host] = winner
        }
        winner
    }

    /**
     * Streams scanned JPEG page(s) directly from the printer's /NextDocument HTTP socket to disk
     * while concurrently decoding progressive top-to-bottom strips via [onProgress].
     * For ADF feeders, automatically continues pulling consecutive sheets until the feeder is empty (HTTP 404).
     */
    suspend fun scanSinglePageToFile(
        capabilities: ScannerCapabilities,
        settings: ScanSettings,
        destFile: File,
        allocateExtraPageFile: (() -> File)? = null,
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
                statusMessage = "Warming up scanner (${settings.dpi} DPI)..."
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

        val isAdfScan = settings.source == ScanSource.ADF && capabilities.hasAdf
        val sourceVal = if (isAdfScan) "Feeder" else "Platen"

        val preferredIntent = selectHardwareIntent(capabilities, settings)
        val preferredCompression = capabilities.minCompressionFactor

        var jobUrl: String? = null
        try {
            val initResult = submitScanJobWithFallback(
                client = client,
                capabilities = capabilities,
                source = sourceVal,
                colorMode = actualColor,
                dpi = actualDpi,
                width300 = widthUnits,
                height300 = heightUnits,
                intent = preferredIntent,
                compressionFactor = preferredCompression
            )
            if (initResult.error != null) return@withContext initResult.error
            jobUrl = initResult.jobUrl

            val resolvedJobUrl = jobUrl!!
            activeScanJobUrl = resolvedJobUrl
            val nextDocUrl = "${resolvedJobUrl.trimEnd('/')}/NextDocument"

            val savedFiles = mutableListOf<File>()
            var lastError = "Failed to retrieve scanned image."
            var keepFetchingPages = true

            while (keepFetchingPages && !cancelRequested.get()) {
                val targetFile = if (savedFiles.isEmpty()) {
                    destFile
                } else {
                    allocateExtraPageFile?.invoke() ?: run {
                        keepFetchingPages = false
                        null
                    }
                } ?: break

                var attempt = 1
                var pageDone = false
                val pageNumber = savedFiles.size + 1

                while (attempt <= 12 && !pageDone && !cancelRequested.get()) {
                    val docReq = Request.Builder().url(nextDocUrl).get().build()
                    val docCall = client.newCall(docReq)
                    activeDocumentCall = docCall

                    docCall.execute().use { docResp ->
                        when {
                            docResp.isSuccessful -> {
                                val body = docResp.body
                                if (body != null) {
                                    streamBodyWithProgressivePreview(
                                        inputStream = body.byteStream(),
                                        destFile = targetFile,
                                        defaultAspect = defaultAspect,
                                        applyBwFilter = settings.colorMode == ScanColorMode.BLACK_AND_WHITE,
                                        pageLabelPrefix = if (isAdfScan) "Scanning feeder p.$pageNumber" else "Scanning flatbed",
                                        onProgress = onProgress
                                    )
                                    if (!cancelRequested.get() && targetFile.length() > 128L && isValidImageFile(targetFile)) {
                                        savedFiles.add(targetFile)
                                        pageDone = true
                                        if (!isAdfScan || allocateExtraPageFile == null) {
                                            keepFetchingPages = false
                                        }
                                    } else {
                                        targetFile.delete()
                                        lastError = if (cancelRequested.get()) "Scan canceled"
                                        else "Scanner returned an unsupported document stream."
                                        pageDone = true
                                        keepFetchingPages = false
                                    }
                                } else {
                                    targetFile.delete()
                                    pageDone = true
                                    keepFetchingPages = false
                                }
                            }
                            docResp.code == 503 -> {
                                onProgress(
                                    LiveScanFrame(
                                        stripBitmap = null,
                                        progressFraction = 0.02f,
                                        pageAspectRatio = defaultAspect,
                                        bytesReceived = 0L,
                                        statusMessage = "Calibrating scanner lamp..."
                                    )
                                )
                                delay(240L)
                                lastError = "Scanner warming up..."
                            }
                            docResp.code == 404 && savedFiles.isNotEmpty() -> {
                                // Standard eSCL end-of-job signal once all ADF sheets have been delivered
                                targetFile.delete()
                                pageDone = true
                                keepFetchingPages = false
                            }
                            else -> {
                                targetFile.delete()
                                lastError = if (isAdfScan && docResp.code == 404) {
                                    "No paper detected in the Automatic Document Feeder."
                                } else {
                                    "Failed reading scanned page (HTTP ${docResp.code})."
                                }
                                pageDone = true
                                keepFetchingPages = false
                            }
                        }
                    }
                    attempt++
                }

                if (!pageDone) {
                    targetFile.delete()
                    keepFetchingPages = false
                }
            }

            cleanupJobQuietly(client, resolvedJobUrl)
            if (cancelRequested.get()) {
                savedFiles.forEach { it.delete() }
                destFile.delete()
                ScanOutcome.Error("Scan canceled")
            } else if (savedFiles.isNotEmpty()) {
                ScanOutcome.Success(
                    imageFile = savedFiles.first(),
                    additionalFiles = savedFiles.drop(1)
                )
            } else {
                destFile.delete()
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

    private data class CreateJobResult(
        val jobUrl: String? = null,
        val error: ScanOutcome.Error? = null
    )

    private fun submitScanJobWithFallback(
        client: okhttp3.OkHttpClient,
        capabilities: ScannerCapabilities,
        source: String,
        colorMode: String,
        dpi: Int,
        width300: Int,
        height300: Int,
        intent: String?,
        compressionFactor: Int?
    ): CreateJobResult {
        val hasOptionalTags = intent != null || compressionFactor != null
        val primaryXml = buildScanSettingsXml(
            source = source,
            colorMode = colorMode,
            dpi = dpi,
            width300 = width300,
            height300 = height300,
            intent = intent,
            compressionFactor = compressionFactor
        )

        val firstAttempt = executeCreateScanJob(client, capabilities.baseUrl, primaryXml)
        if (firstAttempt.first != null || !hasOptionalTags) {
            return CreateJobResult(jobUrl = firstAttempt.first, error = firstAttempt.second)
        }

        // If a strict eSCL firmware rejected optional Intent/CompressionFactor tags (e.g. HTTP 400),
        // immediately fall back to the minimal baseline ScanSettings XML.
        val code = firstAttempt.third
        if (code == 400 || code == 409 || code == 415 || code == 422 || code == 500) {
            val fallbackXml = buildScanSettingsXml(
                source = source,
                colorMode = colorMode,
                dpi = dpi,
                width300 = width300,
                height300 = height300,
                intent = null,
                compressionFactor = null
            )
            val retry = executeCreateScanJob(client, capabilities.baseUrl, fallbackXml)
            return CreateJobResult(jobUrl = retry.first, error = retry.second)
        }

        return CreateJobResult(jobUrl = null, error = firstAttempt.second)
    }

    private fun executeCreateScanJob(
        client: okhttp3.OkHttpClient,
        baseUrl: String,
        xmlPayload: String
    ): Triple<String?, ScanOutcome.Error?, Int> {
        val req = Request.Builder()
            .url("$baseUrl/ScanJobs")
            .post(xmlPayload.toRequestBody("text/xml; charset=utf-8".toMediaType()))
            .build()
        val call = client.newCall(req)
        activeDocumentCall = call
        call.execute().use { resp ->
            if (resp.code != 201 && !resp.isSuccessful) {
                val reason = when (resp.code) {
                    409 -> "Scanner is busy or finishing previous job. Try again in a moment."
                    503 -> "Scanner unavailable — check scanner lid or paper feeder."
                    else -> "Scanner rejected scan request (HTTP ${resp.code})."
                }
                return Triple(null, ScanOutcome.Error(reason), resp.code)
            }
            val loc = resp.header("Location")
                ?: return Triple(null, ScanOutcome.Error("Scanner accepted job but returned no Location header."), resp.code)
            return Triple(resolveJobLocation(baseUrl, loc), null, resp.code)
        }
    }

    private fun selectHardwareIntent(capabilities: ScannerCapabilities, settings: ScanSettings): String? {
        if (capabilities.supportedIntents.isEmpty()) return null
        val candidates = if (settings.paperSize == ScanPaperSize.PHOTO_4X6) {
            listOf("Photo", "TextAndGraphic", "Document")
        } else {
            listOf("TextAndGraphic", "Document")
        }
        for (preferred in candidates) {
            val match = capabilities.supportedIntents.firstOrNull { it.equals(preferred, ignoreCase = true) }
            if (match != null) return match
        }
        return null
    }

    /**
     * Reads 32 KB chunks from the scanner's HTTP stream into a 64 KB buffered [destFile] stream
     * while a companion coroutine decodes progressive JPEG scanlines from zero-copy buffer snapshots.
     */
    private suspend fun streamBodyWithProgressivePreview(
        inputStream: java.io.InputStream,
        destFile: File,
        defaultAspect: Float,
        applyBwFilter: Boolean,
        pageLabelPrefix: String,
        onProgress: (LiveScanFrame) -> Unit
    ) = coroutineScope {
        val bufferLock = Any()
        val liveBuffer = ProgressiveByteAccumulator()
        val streamFinished = AtomicBoolean(false)

        val previewJob = launch(Dispatchers.Default) {
            var lastDecodedSize = 0
            var highestFraction = 0.02f

            while (isActive && !streamFinished.get() && !cancelRequested.get()) {
                delay(110L)
                val snapshot: Pair<ByteArray, Int>? = synchronized(bufferLock) {
                    val (arr, curSize) = liveBuffer.snapshot()
                    if (curSize >= lastDecodedSize + 4096) {
                        lastDecodedSize = curSize
                        arr to curSize
                    } else {
                        null
                    }
                }

                if (snapshot != null) {
                    val frame = ProgressiveScanDecoder.decodePartialPreview(
                        prefixBytes = snapshot.first,
                        length = snapshot.second,
                        previousFraction = highestFraction,
                        applyBwFilter = applyBwFilter,
                        statusPrefix = pageLabelPrefix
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
                BufferedOutputStream(FileOutputStream(destFile), DISK_BUFFER_BYTES).use { bos ->
                    val chunk = ByteArray(SOCKET_CHUNK_BYTES)
                    while (!cancelRequested.get()) {
                        val read = input.read(chunk)
                        if (read <= 0) break
                        bos.write(chunk, 0, read)
                        synchronized(bufferLock) {
                            liveBuffer.append(chunk, 0, read)
                        }
                    }
                    bos.flush()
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
}

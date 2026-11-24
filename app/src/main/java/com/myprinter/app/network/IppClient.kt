package com.myprinter.app.network

import android.content.Context
import android.graphics.Bitmap
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicInteger

data class SupplyCartridge(
    val name: String,
    val levelPercent: Int, // 0..100, or -1 if unknown
    val colorHex: String,
    val isTriColor: Boolean = false
)

data class IppPrinterStatus(
    val isOnline: Boolean,
    val printerName: String = "",
    val makeAndModel: String = "",
    val serialNumber: String = "",
    val uuid: String = "",
    val stateCode: Int = 3, // 3=idle, 4=processing, 5=stopped
    val stateMessage: String = "Ready",
    val stateReasons: List<String> = emptyList(),
    val supportedFormats: List<String> = emptyList(),
    val supportedMedia: List<String> = emptyList(),
    val supportsColor: Boolean = true,
    val supportsDuplex: Boolean = false,
    val supplies: List<SupplyCartridge> = emptyList(),
    val ewsUrl: String? = null
)

data class PrintJobRequest(
    val jobName: String,
    val copies: Int = 1,
    val color: Boolean = true,
    val duplex: Boolean = false,
    val mediaSize: String = "iso_a4_210x297mm", // or na_letter_8.5x11in, na_index-4x6_4x6in
    val quality: Int = 5, // 3=draft, 4=normal, 5=best
    val dpi: Int = 300,
    val landscape: Boolean = false
)

data class PrintResult(
    val success: Boolean,
    val message: String,
    val ippJobId: Int? = null
)

data class IppSpoolJob(
    val jobId: Int,
    val jobName: String,
    val userName: String,
    val stateCode: Int,
    val stateLabel: String,
    val isActive: Boolean
)

/**
 * Native RFC 8010 / 8011 IPP 2.0 client over HTTP/HTTPS with PWG-Raster, PDF, JPEG, Raw 9100,
 * live queue inspection (Get-Jobs), and hardware job cancellation (Cancel-Job).
 */
class IppClient(private val context: Context) {

    private val requestCounter = AtomicInteger(100)

    @Volatile
    private var activeHttpCall: okhttp3.Call? = null

    companion object {
        private const val IPP_MAJOR = 2
        private const val IPP_MINOR = 0

        private const val OP_PRINT_JOB = 0x0002
        private const val OP_VALIDATE_JOB = 0x0004
        private const val OP_CANCEL_JOB = 0x0008
        private const val OP_GET_JOBS = 0x000A
        private const val OP_GET_PRINTER_ATTRIBUTES = 0x000B

        private const val TAG_OPERATION_ATTRIBUTES = 0x01
        private const val TAG_JOB_ATTRIBUTES = 0x02
        private const val TAG_END_OF_ATTRIBUTES = 0x03
        private const val TAG_PRINTER_ATTRIBUTES = 0x04

        private const val TAG_INTEGER = 0x21
        private const val TAG_BOOLEAN = 0x22
        private const val TAG_ENUM = 0x23
        private const val TAG_OCTET_STRING = 0x30
        private const val TAG_TEXT_WITHOUT_LANGUAGE = 0x41
        private const val TAG_NAME_WITHOUT_LANGUAGE = 0x42
        private const val TAG_KEYWORD = 0x44
        private const val TAG_URI = 0x45
        private const val TAG_CHARSET = 0x47
        private const val TAG_NATURAL_LANGUAGE = 0x48
        private const val TAG_MIME_MEDIA_TYPE = 0x49

        val CANDIDATE_IPP_PATHS = listOf(
            "/ipp/print",
            "/ipp/printer",
            "/ipp",
            "/printers/printer"
        )
    }

    fun queryPrinterStatus(
        host: String,
        port: Int = 631,
        ippPath: String = "/ipp/print",
        useTls: Boolean = false
    ): IppPrinterStatus? {
        val scheme = if (useTls) "https" else "http"
        val httpScheme = if (useTls) "ipps" else "ipp"
        val cleanPath = if (ippPath.startsWith("/")) ippPath else "/$ippPath"
        val printerUri = "$httpScheme://$host:$port$cleanPath"
        val httpUrl = "$scheme://$host:$port$cleanPath"

        val payload = buildGetAttributesPayload(printerUri)
        val client = WifiNetworkHelper.createLanHttpClient(context, connectTimeoutMs = 3_500L, readTimeoutMs = 6_000L)

        val request = Request.Builder()
            .url(httpUrl)
            .header("Content-Type", "application/ipp")
            .post(object : RequestBody() {
                override fun contentType() = "application/ipp".toMediaType()
                override fun contentLength() = payload.size.toLong()
                override fun writeTo(sink: BufferedSink) {
                    sink.write(payload)
                }
            })
            .build()

        return try {
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val bytes = resp.body?.bytes() ?: return null
                parsePrinterAttributesResponse(host, bytes)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun findWorkingIppEndpoint(host: String, preferredPort: Int = 631, preferredPath: String? = null): Pair<Int, String>? {
        val paths = buildList {
            if (!preferredPath.isNullOrBlank()) add(if (preferredPath.startsWith("/")) preferredPath else "/$preferredPath")
            addAll(CANDIDATE_IPP_PATHS)
        }.distinct()

        for (path in paths) {
            val status = queryPrinterStatus(host, preferredPort, path, useTls = false)
                ?: queryPrinterStatus(host, preferredPort, path, useTls = true)
            if (status != null) {
                return preferredPort to path
            }
        }
        return null
    }

    fun sendPdfOrRasterJob(
        host: String,
        port: Int,
        ippPath: String,
        useTls: Boolean,
        supportedFormats: List<String>,
        rawPdfBytes: ByteArray?,
        pageBitmapsProvider: (() -> Pair<Int, Sequence<Bitmap>>)?,
        singleJpegBytes: ByteArray? = null,
        jobRequest: PrintJobRequest
    ): PrintResult {
        val lowerFormats = supportedFormats.map { it.lowercase() }

        // 1. Prefer direct JPEG when printing a single photo and printer accepts image/jpeg
        if (singleJpegBytes != null && lowerFormats.contains("image/jpeg")) {
            val res = submitIppPrintJob(host, port, ippPath, useTls, "image/jpeg", jobRequest) { out ->
                out.write(singleJpegBytes)
            }
            if (res.success) return res
        }

        // 2. Prefer direct PDF when printer advertises application/pdf and raw PDF is unchanged
        if (rawPdfBytes != null && lowerFormats.contains("application/pdf")) {
            val res = submitIppPrintJob(host, port, ippPath, useTls, "application/pdf", jobRequest) { out ->
                out.write(rawPdfBytes)
            }
            if (res.success) return res
        }

        // 3. Universal Mopria / AirPrint PWG-Raster (essential for HP DeskJet 2700 & consumer inkjets)
        if (pageBitmapsProvider != null) {
            val (pageWPt, pageHPt) = resolvePointsForMedia(jobRequest.mediaSize, jobRequest.landscape)
            val rasterConfig = PwgRasterEncoder.PageConfig(
                dpi = jobRequest.dpi,
                color = jobRequest.color,
                pageWidthPoints = pageWPt,
                pageHeightPoints = pageHPt,
                copies = jobRequest.copies,
                duplex = jobRequest.duplex
            )
            val res = submitIppPrintJob(host, port, ippPath, useTls, "image/pwg-raster", jobRequest) { out ->
                val (totalPages, seq) = pageBitmapsProvider()
                PwgRasterEncoder.writeDocument(seq, totalPages, rasterConfig, out)
            }
            if (res.success) return res
        }

        // 4. Fallback: try direct PDF over IPP even if formats weren't listed, then Raw TCP 9100
        if (rawPdfBytes != null) {
            val res = submitIppPrintJob(host, port, ippPath, useTls, "application/pdf", jobRequest) { out ->
                out.write(rawPdfBytes)
            }
            if (res.success) return res

            val raw9100 = sendRaw9100(host, rawPdfBytes)
            if (raw9100.success) return raw9100
        }

        return PrintResult(false, "Printer rejected the print job or is unreachable on Wi-Fi LAN.")
    }

    private fun submitIppPrintJob(
        host: String,
        port: Int,
        ippPath: String,
        useTls: Boolean,
        mimeType: String,
        job: PrintJobRequest,
        documentWriter: (java.io.OutputStream) -> Unit
    ): PrintResult {
        val scheme = if (useTls) "https" else "http"
        val ippScheme = if (useTls) "ipps" else "ipp"
        val cleanPath = if (ippPath.startsWith("/")) ippPath else "/$ippPath"
        val printerUri = "$ippScheme://$host:$port$cleanPath"
        val httpUrl = "$scheme://$host:$port$cleanPath"

        val headerBytes = buildPrintJobHeader(printerUri, mimeType, job)
        val client = WifiNetworkHelper.createLanHttpClient(context, connectTimeoutMs = 8_000L, readTimeoutMs = 120_000L)

        val body = object : RequestBody() {
            override fun contentType() = "application/ipp".toMediaType()
            override fun writeTo(sink: BufferedSink) {
                sink.write(headerBytes)
                documentWriter(sink.outputStream())
            }
        }

        val request = Request.Builder()
            .url(httpUrl)
            .header("Content-Type", "application/ipp")
            .post(body)
            .build()

        val call = client.newCall(request)
        activeHttpCall = call
        return try {
            call.execute().use { resp ->
                val respBytes = resp.body?.bytes()
                if (!resp.isSuccessful || respBytes == null || respBytes.size < 8) {
                    return PrintResult(false, "HTTP ${resp.code} from printer at $host:$port")
                }
                val statusCode = ((respBytes[2].toInt() and 0xFF) shl 8) or (respBytes[3].toInt() and 0xFF)
                val parsedAttrs = parseGenericAttributes(respBytes)
                val jobId = parsedAttrs["job-id"]?.firstOrNull()?.toIntOrNull()
                val statusMsg = parsedAttrs["status-message"]?.firstOrNull()
                if (statusCode in 0x0000..0x00FF) {
                    PrintResult(true, statusMsg ?: "Print job accepted by printer", jobId)
                } else {
                    PrintResult(
                        false,
                        statusMsg ?: "IPP error 0x${statusCode.toString(16).uppercase()} for format $mimeType"
                    )
                }
            }
        } catch (e: Exception) {
            val msg = if (call.isCanceled()) "Print transfer canceled"
            else "Network error talking to printer: ${e.localizedMessage ?: "timeout"}"
            PrintResult(false, msg)
        } finally {
            if (activeHttpCall === call) {
                activeHttpCall = null
            }
        }
    }

    fun abortActiveTransfer() {
        runCatching { activeHttpCall?.cancel() }
    }

    /**
     * Queries the printer's IPP spool queue via RFC 8011 Get-Jobs (0x000A).
     */
    fun queryPrinterJobs(
        host: String,
        port: Int = 631,
        ippPath: String = "/ipp/print",
        useTls: Boolean = false,
        activeOnly: Boolean = true
    ): List<IppSpoolJob> {
        val scheme = if (useTls) "https" else "http"
        val ippScheme = if (useTls) "ipps" else "ipp"
        val cleanPath = if (ippPath.startsWith("/")) ippPath else "/$ippPath"
        val printerUri = "$ippScheme://$host:$port$cleanPath"
        val httpUrl = "$scheme://$host:$port$cleanPath"

        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        out.writeByte(IPP_MAJOR)
        out.writeByte(IPP_MINOR)
        out.writeShort(OP_GET_JOBS)
        out.writeInt(requestCounter.incrementAndGet())
        out.writeByte(TAG_OPERATION_ATTRIBUTES)
        writeStringAttr(out, TAG_CHARSET, "attributes-charset", "utf-8")
        writeStringAttr(out, TAG_NATURAL_LANGUAGE, "attributes-natural-language", "en")
        writeStringAttr(out, TAG_URI, "printer-uri", printerUri)
        writeStringAttr(out, TAG_NAME_WITHOUT_LANGUAGE, "requesting-user-name", "MyPrinter")
        writeStringAttr(out, TAG_KEYWORD, "which-jobs", if (activeOnly) "not-completed" else "completed")
        listOf("job-id", "job-name", "job-originating-user-name", "job-state", "job-state-reasons").forEachIndexed { idx, attr ->
            writeStringAttr(out, TAG_KEYWORD, if (idx == 0) "requested-attributes" else "", attr)
        }
        out.writeByte(TAG_END_OF_ATTRIBUTES)
        out.flush()
        val payload = baos.toByteArray()

        val client = WifiNetworkHelper.createLanHttpClient(context, connectTimeoutMs = 2_500L, readTimeoutMs = 4_500L)
        val request = Request.Builder()
            .url(httpUrl)
            .header("Content-Type", "application/ipp")
            .post(object : RequestBody() {
                override fun contentType() = "application/ipp".toMediaType()
                override fun contentLength() = payload.size.toLong()
                override fun writeTo(sink: BufferedSink) {
                    sink.write(payload)
                }
            })
            .build()

        return try {
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val bytes = resp.body?.bytes() ?: return emptyList()
                parseJobAttributeGroups(bytes)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Cancels a queued or active IPP print job via RFC 8011 Cancel-Job (0x0008).
     */
    fun cancelIppJob(
        host: String,
        port: Int = 631,
        ippPath: String = "/ipp/print",
        useTls: Boolean = false,
        jobId: Int,
        requestingUser: String = "MyPrinter"
    ): Boolean {
        val scheme = if (useTls) "https" else "http"
        val ippScheme = if (useTls) "ipps" else "ipp"
        val cleanPath = if (ippPath.startsWith("/")) ippPath else "/$ippPath"
        val printerUri = "$ippScheme://$host:$port$cleanPath"
        val httpUrl = "$scheme://$host:$port$cleanPath"

        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        out.writeByte(IPP_MAJOR)
        out.writeByte(IPP_MINOR)
        out.writeShort(OP_CANCEL_JOB)
        out.writeInt(requestCounter.incrementAndGet())
        out.writeByte(TAG_OPERATION_ATTRIBUTES)
        writeStringAttr(out, TAG_CHARSET, "attributes-charset", "utf-8")
        writeStringAttr(out, TAG_NATURAL_LANGUAGE, "attributes-natural-language", "en")
        writeStringAttr(out, TAG_URI, "printer-uri", printerUri)
        writeIntAttr(out, TAG_INTEGER, "job-id", jobId)
        writeStringAttr(out, TAG_NAME_WITHOUT_LANGUAGE, "requesting-user-name", requestingUser.ifBlank { "MyPrinter" })
        out.writeByte(TAG_END_OF_ATTRIBUTES)
        out.flush()
        val payload = baos.toByteArray()

        val client = WifiNetworkHelper.createLanHttpClient(context, connectTimeoutMs = 3_000L, readTimeoutMs = 6_000L)
        val request = Request.Builder()
            .url(httpUrl)
            .header("Content-Type", "application/ipp")
            .post(object : RequestBody() {
                override fun contentType() = "application/ipp".toMediaType()
                override fun contentLength() = payload.size.toLong()
                override fun writeTo(sink: BufferedSink) {
                    sink.write(payload)
                }
            })
            .build()

        return try {
            client.newCall(request).execute().use { resp ->
                val respBytes = resp.body?.bytes()
                if (!resp.isSuccessful || respBytes == null || respBytes.size < 4) return false
                val statusCode = ((respBytes[2].toInt() and 0xFF) shl 8) or (respBytes[3].toInt() and 0xFF)
                statusCode in 0x0000..0x00FF
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun parseJobAttributeGroups(bytes: ByteArray): List<IppSpoolJob> {
        val groups = mutableListOf<MutableMap<String, MutableList<String>>>()
        if (bytes.size <= 8) return emptyList()
        val input = DataInputStream(ByteArrayInputStream(bytes, 8, bytes.size - 8))
        var currentGroup: MutableMap<String, MutableList<String>>? = null
        var currentAttrName = ""

        try {
            while (input.available() > 0) {
                val tag = input.readUnsignedByte()
                if (tag == TAG_END_OF_ATTRIBUTES) break
                if (tag in 0x00..0x0F) {
                    currentAttrName = ""
                    currentGroup = if (tag == TAG_JOB_ATTRIBUTES) {
                        LinkedHashMap<String, MutableList<String>>().also { groups.add(it) }
                    } else null
                    continue
                }
                if (input.available() < 2) break
                val nameLen = input.readUnsignedShort()
                if (nameLen > 0) {
                    val nameBuf = ByteArray(nameLen)
                    input.readFully(nameBuf)
                    currentAttrName = String(nameBuf, StandardCharsets.UTF_8)
                }
                if (input.available() < 2) break
                val valLen = input.readUnsignedShort()
                val valBuf = ByteArray(valLen)
                if (valLen > 0) input.readFully(valBuf)

                val strVal = when (tag) {
                    TAG_INTEGER, TAG_ENUM -> if (valLen == 4) {
                        val v = ((valBuf[0].toInt() and 0xFF) shl 24) or
                            ((valBuf[1].toInt() and 0xFF) shl 16) or
                            ((valBuf[2].toInt() and 0xFF) shl 8) or
                            (valBuf[3].toInt() and 0xFF)
                        v.toString()
                    } else ""
                    TAG_BOOLEAN -> if (valLen >= 1 && valBuf[0].toInt() != 0) "true" else "false"
                    else -> String(valBuf, StandardCharsets.UTF_8).trim { it <= ' ' || it == '\u0000' }
                }

                if (currentGroup != null && currentAttrName.isNotEmpty() && strVal.isNotEmpty()) {
                    currentGroup.getOrPut(currentAttrName) { mutableListOf() }.add(strVal)
                }
            }
        } catch (_: Exception) {
        }

        return groups.mapNotNull { g ->
            val id = g["job-id"]?.firstOrNull()?.toIntOrNull() ?: return@mapNotNull null
            val name = g["job-name"]?.firstOrNull().orEmpty().ifBlank { "Print Job #$id" }
            val user = g["job-originating-user-name"]?.firstOrNull().orEmpty().ifBlank { "MyPrinter" }
            val stateCode = g["job-state"]?.firstOrNull()?.toIntOrNull() ?: 5
            val stateLabel = when (stateCode) {
                3 -> "Pending"
                4 -> "Held"
                5 -> "Printing"
                6 -> "Stopped"
                7 -> "Canceled"
                8 -> "Aborted"
                9 -> "Completed"
                else -> "Active"
            }
            IppSpoolJob(
                jobId = id,
                jobName = name,
                userName = user,
                stateCode = stateCode,
                stateLabel = stateLabel,
                isActive = stateCode in 3..6
            )
        }
    }

    private fun sendRaw9100(host: String, data: ByteArray): PrintResult {
        return try {
            val sf = WifiNetworkHelper.getWifiSocketFactory(context)
            sf.createSocket().use { socket ->
                socket.connect(InetSocketAddress(host, 9100), 4_000)
                socket.soTimeout = 30_000
                socket.getOutputStream().use { out ->
                    out.write(data)
                    out.flush()
                }
            }
            PrintResult(true, "Sent via JetDirect Raw Port 9100")
        } catch (e: Exception) {
            PrintResult(false, "Port 9100 unavailable: ${e.localizedMessage}")
        }
    }

    private fun resolvePointsForMedia(media: String, landscape: Boolean): Pair<Int, Int> {
        val base = when {
            media.contains("letter") -> 612 to 792
            media.contains("legal") -> 612 to 1008
            media.contains("4x6") -> 288 to 432
            media.contains("5x7") -> 360 to 504
            else -> 595 to 842 // ISO A4
        }
        return if (landscape) base.second to base.first else base
    }

    private fun buildGetAttributesPayload(printerUri: String): ByteArray {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        out.writeByte(IPP_MAJOR)
        out.writeByte(IPP_MINOR)
        out.writeShort(OP_GET_PRINTER_ATTRIBUTES)
        out.writeInt(requestCounter.incrementAndGet())

        out.writeByte(TAG_OPERATION_ATTRIBUTES)
        writeStringAttr(out, TAG_CHARSET, "attributes-charset", "utf-8")
        writeStringAttr(out, TAG_NATURAL_LANGUAGE, "attributes-natural-language", "en")
        writeStringAttr(out, TAG_URI, "printer-uri", printerUri)
        writeStringAttr(out, TAG_NAME_WITHOUT_LANGUAGE, "requesting-user-name", "MyPrinter")

        val requested = listOf(
            "printer-name",
            "printer-make-and-model",
            "printer-state",
            "printer-state-reasons",
            "printer-uuid",
            "printer-more-info",
            "document-format-supported",
            "media-supported",
            "sides-supported",
            "print-color-mode-supported",
            "marker-names",
            "marker-levels",
            "marker-colors",
            "marker-types"
        )
        requested.forEachIndexed { idx, attr ->
            writeStringAttr(out, TAG_KEYWORD, if (idx == 0) "requested-attributes" else "", attr)
        }

        out.writeByte(TAG_END_OF_ATTRIBUTES)
        out.flush()
        return baos.toByteArray()
    }

    private fun buildPrintJobHeader(printerUri: String, mimeType: String, job: PrintJobRequest): ByteArray {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        out.writeByte(IPP_MAJOR)
        out.writeByte(IPP_MINOR)
        out.writeShort(OP_PRINT_JOB)
        out.writeInt(requestCounter.incrementAndGet())

        // Operation attributes
        out.writeByte(TAG_OPERATION_ATTRIBUTES)
        writeStringAttr(out, TAG_CHARSET, "attributes-charset", "utf-8")
        writeStringAttr(out, TAG_NATURAL_LANGUAGE, "attributes-natural-language", "en")
        writeStringAttr(out, TAG_URI, "printer-uri", printerUri)
        writeStringAttr(out, TAG_NAME_WITHOUT_LANGUAGE, "requesting-user-name", "MyPrinter")
        writeStringAttr(out, TAG_NAME_WITHOUT_LANGUAGE, "job-name", job.jobName.take(80))
        writeStringAttr(out, TAG_MIME_MEDIA_TYPE, "document-format", mimeType)

        // Job template attributes
        out.writeByte(TAG_JOB_ATTRIBUTES)
        if (mimeType != "image/pwg-raster") {
            writeIntAttr(out, TAG_INTEGER, "copies", job.copies.coerceIn(1, 99))
        }
        writeStringAttr(out, TAG_KEYWORD, "media", job.mediaSize)
        writeStringAttr(
            out,
            TAG_KEYWORD,
            "print-color-mode",
            if (job.color) "color" else "monochrome"
        )
        writeStringAttr(
            out,
            TAG_KEYWORD,
            "sides",
            if (job.duplex) "two-sided-long-edge" else "one-sided"
        )
        writeIntAttr(out, TAG_ENUM, "print-quality", job.quality.coerceIn(3, 5))

        out.writeByte(TAG_END_OF_ATTRIBUTES)
        out.flush()
        return baos.toByteArray()
    }

    private fun writeStringAttr(out: DataOutputStream, valueTag: Int, name: String, value: String) {
        out.writeByte(valueTag)
        val nameBytes = name.toByteArray(StandardCharsets.UTF_8)
        out.writeShort(nameBytes.size)
        out.write(nameBytes)
        val valBytes = value.toByteArray(StandardCharsets.UTF_8)
        out.writeShort(valBytes.size)
        out.write(valBytes)
    }

    private fun writeIntAttr(out: DataOutputStream, valueTag: Int, name: String, value: Int) {
        out.writeByte(valueTag)
        val nameBytes = name.toByteArray(StandardCharsets.UTF_8)
        out.writeShort(nameBytes.size)
        out.write(nameBytes)
        out.writeShort(4)
        out.writeInt(value)
    }

    private fun parsePrinterAttributesResponse(host: String, bytes: ByteArray): IppPrinterStatus? {
        if (bytes.size < 8) return null
        val attrs = parseGenericAttributes(bytes)
        val makeModel = attrs["printer-make-and-model"]?.firstOrNull().orEmpty()
        val printerName = attrs["printer-name"]?.firstOrNull().orEmpty().ifBlank { makeModel.ifBlank { host } }
        val stateCode = attrs["printer-state"]?.firstOrNull()?.toIntOrNull() ?: 3
        val reasons = attrs["printer-state-reasons"].orEmpty().filter { it != "none" }
        val stateMsg = when (stateCode) {
            3 -> "Ready"
            4 -> "Printing..."
            5 -> reasons.firstOrNull()?.replace('-', ' ')?.replaceFirstChar { it.uppercase() } ?: "Paused / Attention"
            else -> "Online"
        }

        val formats = attrs["document-format-supported"].orEmpty()
        val media = attrs["media-supported"].orEmpty()
        val sides = attrs["sides-supported"].orEmpty()
        val colorModes = attrs["print-color-mode-supported"].orEmpty()

        val markerNames = attrs["marker-names"].orEmpty()
        val markerLevels = attrs["marker-levels"].orEmpty()
        val markerColors = attrs["marker-colors"].orEmpty()

        val supplies = markerNames.mapIndexed { index, rawName ->
            val level = markerLevels.getOrNull(index)?.toIntOrNull() ?: -1
            val rawColor = markerColors.getOrNull(index).orEmpty()
            val isTri = rawName.contains("tri-color", ignoreCase = true) || rawColor.count { it == '#' } > 1
            val cleanHex = rawColor.split('#').firstOrNull { it.length >= 6 }?.take(6)?.let { "#$it" }
                ?: inferColorHex(rawName)
            SupplyCartridge(
                name = cleanSupplyName(rawName),
                levelPercent = level.coerceIn(-1, 100),
                colorHex = cleanHex,
                isTriColor = isTri
            )
        }

        val uuid = attrs["printer-uuid"]?.firstOrNull()?.removePrefix("urn:uuid:").orEmpty()
        val ewsUrl = WifiNetworkHelper.normalizePrinterEwsUrl(
            rawUrl = attrs["printer-more-info"]?.firstOrNull(),
            ipAddress = host,
            preferHttps = true
        )

        return IppPrinterStatus(
            isOnline = true,
            printerName = printerName,
            makeAndModel = makeModel,
            uuid = uuid,
            stateCode = stateCode,
            stateMessage = stateMsg,
            stateReasons = reasons,
            supportedFormats = formats,
            supportedMedia = media,
            supportsColor = colorModes.isEmpty() || colorModes.any { it.contains("color", ignoreCase = true) },
            supportsDuplex = sides.any { it.contains("two-sided", ignoreCase = true) },
            supplies = supplies,
            ewsUrl = ewsUrl
        )
    }

    private fun cleanSupplyName(raw: String): String {
        val trimmed = raw.trim()
        return when {
            trimmed.contains("tri-color", ignoreCase = true) -> "Tri-Color Ink"
            trimmed.contains("black", ignoreCase = true) -> "Black Ink"
            trimmed.contains("cyan", ignoreCase = true) -> "Cyan"
            trimmed.contains("magenta", ignoreCase = true) -> "Magenta"
            trimmed.contains("yellow", ignoreCase = true) -> "Yellow"
            else -> trimmed.ifBlank { "Ink Cartridge" }
        }
    }

    private fun inferColorHex(name: String): String = when {
        name.contains("cyan", true) -> "#00B0FF"
        name.contains("magenta", true) -> "#E91E63"
        name.contains("yellow", true) -> "#FFD600"
        name.contains("color", true) -> "#7C4DFF"
        else -> "#212121"
    }

    /**
     * Parses RFC 8010 attribute groups safely into a multi-value map.
     */
    fun parseGenericAttributes(bytes: ByteArray): Map<String, List<String>> {
        val result = LinkedHashMap<String, MutableList<String>>()
        if (bytes.size <= 8) return result
        val input = DataInputStream(ByteArrayInputStream(bytes, 8, bytes.size - 8))
        var currentAttrName = ""

        try {
            while (input.available() > 0) {
                val tag = input.readUnsignedByte()
                if (tag == TAG_END_OF_ATTRIBUTES) break
                if (tag in 0x00..0x0F) {
                    // Delimiter tag starting a new group
                    currentAttrName = ""
                    continue
                }
                if (input.available() < 2) break
                val nameLen = input.readUnsignedShort()
                if (nameLen > 0) {
                    val nameBuf = ByteArray(nameLen)
                    input.readFully(nameBuf)
                    currentAttrName = String(nameBuf, StandardCharsets.UTF_8)
                }
                if (input.available() < 2) break
                val valLen = input.readUnsignedShort()
                val valBuf = ByteArray(valLen)
                if (valLen > 0) {
                    input.readFully(valBuf)
                }

                val strVal = when (tag) {
                    TAG_INTEGER, TAG_ENUM -> if (valLen == 4) {
                        val v = ((valBuf[0].toInt() and 0xFF) shl 24) or
                            ((valBuf[1].toInt() and 0xFF) shl 16) or
                            ((valBuf[2].toInt() and 0xFF) shl 8) or
                            (valBuf[3].toInt() and 0xFF)
                        v.toString()
                    } else ""
                    TAG_BOOLEAN -> if (valLen >= 1 && valBuf[0].toInt() != 0) "true" else "false"
                    TAG_TEXT_WITHOUT_LANGUAGE,
                    TAG_NAME_WITHOUT_LANGUAGE,
                    TAG_KEYWORD,
                    TAG_URI,
                    TAG_CHARSET,
                    TAG_NATURAL_LANGUAGE,
                    TAG_MIME_MEDIA_TYPE,
                    TAG_OCTET_STRING -> String(valBuf, StandardCharsets.UTF_8).trim { it <= ' ' || it == '\u0000' }
                    else -> ""
                }

                if (currentAttrName.isNotEmpty() && strVal.isNotEmpty()) {
                    result.getOrPut(currentAttrName) { mutableListOf() }.add(strVal)
                }
            }
        } catch (_: Exception) {
            // Partial buffer read completed safely
        }
        return result
    }
}

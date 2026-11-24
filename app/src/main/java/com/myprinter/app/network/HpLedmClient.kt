package com.myprinter.app.network

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.nio.charset.StandardCharsets
import java.util.Locale

data class HpNetworkDetails(
    val wirelessEnabled: Boolean = true,
    val wirelessConnected: Boolean = true,
    val bonjourName: String = "",
    val ipAddress: String = "",
    val ssid: String = "",
    val macAddress: String = "",
    val hostName: String = "",
    val ethernetConnected: Boolean = false,
    val wifiDirectEnabled: Boolean = false
)

data class HpHardwareJob(
    val jobUrl: String,
    val jobId: Int,
    val category: String,
    val state: String,
    val isActive: Boolean
)

data class HpDeviceDetails(
    val modelName: String = "",
    val bonjourName: String = "",
    val hostName: String = "",
    val productNumber: String = "",
    val serialNumber: String = "",
    val serviceId: String = "",
    val firmwareVersion: String = "",
    val countryRegion: String = "",
    val language: String = "",
    val supplies: List<SupplyCartridge> = emptyList(),
    val statusAlert: String? = null,
    val detailedStatusText: String = "Ready",
    val network: HpNetworkDetails? = null,
    val supportedInternalReports: Set<String> = emptySet()
)

enum class PrinterReportKind(
    val hpJobType: String,
    val title: String,
    val subtitle: String
) {
    STATUS_REPORT(
        hpJobType = "configurationPage",
        title = "Printer status report",
        subtitle = "View ink levels, printer usage information, connectivity status, scan settings, and fax settings."
    ),
    NETWORK_CONFIG(
        hpJobType = "networkSummary",
        title = "Network Configuration Page",
        subtitle = "See your network status settings and the printer IP address."
    ),
    PQ_DIAGNOSTICS(
        hpJobType = "pqDiagnosticsPage",
        title = "PQ Diagnostics Report",
        subtitle = "Identify the source of print quality Issues."
    ),
    WIRELESS_TEST(
        hpJobType = "wirelessNetworkPage",
        title = "Wireless Test Report",
        subtitle = "Access your network status information, Wi-Fi signal strength, and detected networks."
    ),
    WEB_ACCESS(
        hpJobType = "webAccessReport",
        title = "Web Access Report",
        subtitle = "Test your internet connectivity to help identify possible issues."
    )
}

/**
 * Queries HP's Embedded Web Server (LEDM & IoMgmt XML) endpoints in parallel to populate
 * exact General, Network, Supply, and Printable Reports details.
 */
class HpLedmClient(private val context: Context) {

    suspend fun fetchHpDetails(host: String): HpDeviceDetails? = withContext(Dispatchers.IO) {
        val client = WifiNetworkHelper.createLanHttpClient(context, connectTimeoutMs = 1_500L, readTimeoutMs = 3_000L)

        val results = coroutineScope {
            val prod = async { fetchUrl(client, "http://$host/DevMgmt/ProductConfigDyn.xml") }
            val cons = async { fetchUrl(client, "http://$host/DevMgmt/ConsumableConfigDyn.xml") }
            val stat = async { fetchUrl(client, "http://$host/DevMgmt/ProductStatusDyn.xml") }
            val netApps = async { fetchUrl(client, "http://$host/DevMgmt/NetAppsDyn.xml") }
            val ioCfg = async { fetchUrl(client, "http://$host/IoMgmt/IoConfig.xml") }
            val adapters = async { fetchUrl(client, "http://$host/IoMgmt/Adapters") }
            val internalCap = async { fetchUrl(client, "http://$host/DevMgmt/InternalPrintCap.xml") }
            listOf(
                prod.await(),
                cons.await(),
                stat.await(),
                netApps.await(),
                ioCfg.await(),
                adapters.await(),
                internalCap.await()
            )
        }

        val productXml = results[0]
        val consumableXml = results[1]
        val statusXml = results[2]
        val netAppsXml = results[3]
        val ioConfigXml = results[4]
        val adaptersXml = results[5]
        val internalCapXml = results[6]

        if (productXml == null && consumableXml == null && adaptersXml == null) return@withContext null

        var model = ""
        var productNum = ""
        var serialNum = ""
        var serviceId = ""
        var firmware = ""
        var rawCountry = ""
        var rawLang = ""

        if (productXml != null) {
            parseProductConfigXml(productXml) { key, value ->
                when (key) {
                    "MakeAndModel" -> if (model.isEmpty()) model = value
                    "ProductNumber" -> if (productNum.isEmpty()) productNum = value
                    "SerialNumber" -> if (serialNum.isEmpty()) serialNum = value
                    "ServiceID" -> if (serviceId.isEmpty()) serviceId = value
                    "FirmwareRevision" -> if (firmware.isEmpty()) firmware = value
                    "CountryAndRegionName" -> if (rawCountry.isEmpty()) rawCountry = value
                    "DeviceLanguage" -> if (rawLang.isEmpty()) rawLang = value
                }
            }
        }

        var bonjourName = ""
        if (netAppsXml != null) {
            parseXmlTags(netAppsXml) { tag, text ->
                if (tag.equals("ApplicationServiceName", true) && bonjourName.isEmpty()) {
                    bonjourName = text
                }
            }
        }

        var hostName = ""
        if (ioConfigXml != null) {
            parseXmlTags(ioConfigXml) { tag, text ->
                if (tag.equals("Hostname", true) && hostName.isEmpty()) {
                    hostName = text
                }
            }
        }

        val supplies = if (consumableXml != null) parseHpConsumables(consumableXml) else emptyList()

        var alertShort: String? = null
        var detailedStatus = "Ready"
        if (statusXml != null) {
            parseXmlTags(statusXml) { tag, text ->
                if (tag.equals("StatusCategory", true) && !text.equals("ready", true) && !text.equals("genuineHP", true)) {
                    if (alertShort == null) {
                        alertShort = mapHpStatusLabel(text, detailed = false)
                        detailedStatus = mapHpStatusLabel(text, detailed = true)
                    }
                }
            }
        }

        val netDetails = parseAdaptersXml(
            xml = adaptersXml,
            ipAddress = host,
            bonjourName = bonjourName,
            hostName = hostName
        )

        val supportedReports = mutableSetOf<String>()
        if (internalCapXml != null) {
            parseXmlTags(internalCapXml) { tag, text ->
                if (tag.equals("JobType", true)) supportedReports.add(text)
            }
        }

        HpDeviceDetails(
            modelName = model,
            bonjourName = bonjourName,
            hostName = hostName,
            productNumber = productNum,
            serialNumber = serialNum,
            serviceId = serviceId,
            firmwareVersion = firmware,
            countryRegion = formatCountryName(rawCountry),
            language = formatLanguageName(rawLang),
            supplies = supplies,
            statusAlert = alertShort,
            detailedStatusText = detailedStatus,
            network = netDetails,
            supportedInternalReports = supportedReports
        )
    }

    /**
     * Triggers a native internal hardware report print directly on HP printers via
     * POST /DevMgmt/InternalPrintDyn.xml. Returns true if accepted by the printer.
     */
    suspend fun triggerInternalReport(host: String, jobType: String): Boolean = withContext(Dispatchers.IO) {
        val client = WifiNetworkHelper.createLanHttpClient(context, connectTimeoutMs = 4_000L, readTimeoutMs = 12_000L)
        val xmlBody = """
            <?xml version="1.0" encoding="UTF-8"?>
            <ipdyn:InternalPrintDyn xmlns:ipdyn="http://www.hp.com/schemas/imaging/con/ledm/internalprintdyn/2008/03/21">
                <ipdyn:JobType>$jobType</ipdyn:JobType>
            </ipdyn:InternalPrintDyn>
        """.trimIndent()

        return@withContext try {
            val req = Request.Builder()
                .url("http://$host/DevMgmt/InternalPrintDyn.xml")
                .post(xmlBody.toRequestBody("text/xml; charset=utf-8".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                resp.isSuccessful || resp.code == 201 || resp.code == 202
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Fetches the printer's hardware job pool from /Jobs/JobList (supported on HP LEDM printers).
     */
    suspend fun fetchHpJobList(host: String): List<HpHardwareJob> = withContext(Dispatchers.IO) {
        val client = WifiNetworkHelper.createLanHttpClient(context, connectTimeoutMs = 1_500L, readTimeoutMs = 3_000L)
        val xml = fetchUrl(client, "http://$host/Jobs/JobList") ?: return@withContext emptyList()
        val jobs = mutableListOf<HpHardwareJob>()

        try {
            val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))
            var event = parser.eventType
            var inJob = false
            var tag = ""
            var jobUrl = ""
            var category = ""
            var state = ""

            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        tag = parser.name ?: ""
                        if (tag.equals("Job", true)) {
                            inJob = true
                            jobUrl = ""
                            category = ""
                            state = ""
                        }
                    }
                    XmlPullParser.TEXT -> {
                        if (inJob) {
                            val txt = parser.text?.trim().orEmpty()
                            if (txt.isNotEmpty()) {
                                when {
                                    tag.equals("JobUrl", true) -> jobUrl = txt
                                    tag.equals("JobCategory", true) -> category = txt
                                    tag.equals("JobState", true) -> state = txt
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (parser.name.equals("Job", true) && inJob) {
                            inJob = false
                            if (jobUrl.isNotEmpty()) {
                                val idNum = jobUrl.substringAfterLast('/').toIntOrNull() ?: 0
                                val terminal = state.equals("Completed", true) ||
                                    state.equals("Canceled", true) ||
                                    state.equals("Cancelled", true) ||
                                    state.equals("Aborted", true)
                                jobs.add(
                                    HpHardwareJob(
                                        jobUrl = if (jobUrl.startsWith("/")) jobUrl else "/$jobUrl",
                                        jobId = idNum,
                                        category = category.ifBlank { "Print" },
                                        state = state.ifBlank { "Processing" },
                                        isActive = !terminal
                                    )
                                )
                            }
                        }
                        tag = ""
                    }
                }
                event = parser.next()
            }
        } catch (_: Exception) {
        }
        jobs.sortedByDescending { it.jobId }
    }

    /**
     * Cancels a specific job in the HP printer's hardware pool via PUT /Jobs/JobList/{id}.
     */
    suspend fun cancelHpHardwareJob(host: String, jobUrl: String): Boolean = withContext(Dispatchers.IO) {
        val cleanPath = if (jobUrl.startsWith("/")) jobUrl else "/$jobUrl"
        val client = WifiNetworkHelper.createLanHttpClient(context, connectTimeoutMs = 3_000L, readTimeoutMs = 6_000L)
        val payload = """
            <?xml version="1.0" encoding="UTF-8"?>
            <j:Job xmlns:j="http://www.hp.com/schemas/imaging/con/ledm/jobs/2009/04/30">
                <j:JobUrl>$cleanPath</j:JobUrl>
                <j:JobState>Canceled</j:JobState>
            </j:Job>
        """.trimIndent()

        return@withContext try {
            val req = Request.Builder()
                .url("http://$host$cleanPath")
                .put(payload.toRequestBody("text/xml; charset=utf-8".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                resp.isSuccessful
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun parseProductConfigXml(xml: String, onField: (String, String) -> Unit) {
        try {
            val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))
            var event = parser.eventType
            val tagStack = ArrayDeque<String>()

            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        tagStack.addLast(parser.name ?: "")
                    }
                    XmlPullParser.TEXT -> {
                        val txt = parser.text?.trim().orEmpty()
                        val current = tagStack.lastOrNull().orEmpty()
                        if (txt.isNotEmpty() && current.isNotEmpty()) {
                            val insideProductInfo = tagStack.any { it.equals("ProductInformation", true) }
                            when {
                                current.equals("Revision", true) && insideProductInfo ->
                                    onField("FirmwareRevision", txt)
                                current.equals("MakeAndModel", true) -> onField("MakeAndModel", txt)
                                current.equals("ProductNumber", true) -> onField("ProductNumber", txt)
                                current.equals("SerialNumber", true) -> onField("SerialNumber", txt)
                                current.equals("ServiceID", true) -> onField("ServiceID", txt)
                                current.equals("CountryAndRegionName", true) -> onField("CountryAndRegionName", txt)
                                current.equals("DeviceLanguage", true) -> onField("DeviceLanguage", txt)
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
    }

    private fun parseAdaptersXml(
        xml: String?,
        ipAddress: String,
        bonjourName: String,
        hostName: String
    ): HpNetworkDetails {
        if (xml.isNullOrBlank()) {
            return HpNetworkDetails(
                wirelessEnabled = true,
                wirelessConnected = true,
                bonjourName = bonjourName,
                ipAddress = ipAddress,
                hostName = hostName
            )
        }

        var wirelessOn = true
        var wirelessConnected = true
        var ssid = ""
        var mac = ""
        var ethernetConnected = false
        var wifiDirectOn = false

        try {
            val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))
            var event = parser.eventType
            var inAdapter = false
            var currentTag = ""

            var adapterType = ""
            var adapterPower = ""
            var adapterConnected = ""
            var adapterMac = ""
            var adapterSsidHex = ""

            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        currentTag = parser.name ?: ""
                        if (currentTag.equals("Adapter", true)) {
                            inAdapter = true
                            adapterType = ""
                            adapterPower = ""
                            adapterConnected = ""
                            adapterMac = ""
                            adapterSsidHex = ""
                        }
                    }
                    XmlPullParser.TEXT -> {
                        if (inAdapter) {
                            val txt = parser.text?.trim().orEmpty()
                            if (txt.isNotEmpty()) {
                                when {
                                    currentTag.equals("IoMgmtResourceType", true) -> adapterType = txt
                                    currentTag.equals("Power", true) -> adapterPower = txt
                                    currentTag.equals("IsConnected", true) -> adapterConnected = txt
                                    currentTag.equals("MacAddress", true) && adapterMac.isEmpty() -> adapterMac = txt
                                    currentTag.equals("SSID", true) && adapterSsidHex.isEmpty() -> adapterSsidHex = txt
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (parser.name.equals("Adapter", true) && inAdapter) {
                            inAdapter = false
                            when {
                                adapterType.equals("WifiAdapter", true) -> {
                                    wirelessOn = !adapterPower.equals("off", true)
                                    wirelessConnected = adapterConnected.equals("true", true)
                                    mac = formatMacAddress(adapterMac)
                                    ssid = decodeHexOrPlainSsid(adapterSsidHex)
                                }
                                adapterType.equals("AccessPointAdapter", true) -> {
                                    wifiDirectOn = adapterPower.equals("on", true)
                                }
                                adapterType.contains("Ethernet", true) || adapterType.contains("Wired", true) -> {
                                    ethernetConnected = adapterConnected.equals("true", true)
                                }
                            }
                        }
                        currentTag = ""
                    }
                }
                event = parser.next()
            }
        } catch (_: Exception) {
        }

        return HpNetworkDetails(
            wirelessEnabled = wirelessOn,
            wirelessConnected = wirelessConnected,
            bonjourName = bonjourName,
            ipAddress = ipAddress,
            ssid = ssid,
            macAddress = mac,
            hostName = hostName,
            ethernetConnected = ethernetConnected,
            wifiDirectEnabled = wifiDirectOn
        )
    }

    private fun decodeHexOrPlainSsid(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val isEvenHex = trimmed.length >= 4 &&
            trimmed.length % 2 == 0 &&
            trimmed.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
        if (!isEvenHex) return trimmed
        return try {
            val bytes = ByteArray(trimmed.length / 2)
            for (i in bytes.indices) {
                val hi = Character.digit(trimmed[i * 2], 16)
                val lo = Character.digit(trimmed[i * 2 + 1], 16)
                bytes[i] = ((hi shl 4) or lo).toByte()
            }
            val decoded = String(bytes, StandardCharsets.UTF_8).trim { it <= '\u001F' }
            decoded.ifEmpty { trimmed }
        } catch (_: Exception) {
            trimmed
        }
    }

    private fun formatMacAddress(raw: String): String {
        val hex = raw.trim().uppercase(Locale.US).replace(":", "").replace("-", "")
        if (hex.length != 12) return raw.trim()
        return hex.chunked(2).joinToString(":")
    }

    private fun formatCountryName(raw: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) return ""
        if (clean.length == 2) {
            val disp = Locale("", clean.uppercase(Locale.US)).getDisplayCountry(Locale.ENGLISH)
            if (disp.isNotBlank()) return disp
        }
        return clean.split(' ', '-', '_').joinToString(" ") { word ->
            word.lowercase(Locale.US).replaceFirstChar { it.titlecase(Locale.US) }
        }
    }

    private fun formatLanguageName(raw: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) return ""
        val langTag = clean.substringBefore('-').substringBefore('_')
        val disp = Locale(langTag).getDisplayLanguage(Locale.ENGLISH)
        return disp.ifBlank { clean.replaceFirstChar { it.titlecase(Locale.US) } }
    }

    private fun mapHpStatusLabel(category: String, detailed: Boolean): String {
        return when {
            category.equals("trayEmpty", true) -> if (detailed) "Tray Empty or Open" else "Tray Empty"
            category.equals("doorOpen", true) -> "Door Open"
            category.equals("paperJam", true) || category.contains("jam", true) -> "Paper Jam"
            category.equals("inPowerSave", true) -> "Sleep Mode"
            category.contains("processing", true) || category.contains("printing", true) -> "Printing..."
            else -> category.replace(Regex("([a-z])([A-Z])"), "$1 $2").replaceFirstChar { it.uppercase() }
        }
    }

    private fun fetchUrl(client: okhttp3.OkHttpClient, url: String): String? {
        return try {
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseHpConsumables(xml: String): List<SupplyCartridge> {
        val list = mutableListOf<SupplyCartridge>()
        try {
            val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))
            var event = parser.eventType
            var inConsumable = false
            var tag = ""
            var colorCode = ""
            var percent = -1
            var station = ""

            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        tag = parser.name ?: ""
                        if (tag.equals("ConsumableInfo", true)) {
                            inConsumable = true
                            colorCode = ""
                            percent = -1
                            station = ""
                        }
                    }
                    XmlPullParser.TEXT -> {
                        if (inConsumable) {
                            val txt = parser.text?.trim().orEmpty()
                            if (txt.isNotEmpty()) {
                                when {
                                    tag.equals("ConsumableLabelCode", true) -> colorCode = txt
                                    tag.equals("ConsumablePercentageLevelRemaining", true) ->
                                        txt.toIntOrNull()?.let { percent = it }
                                    tag.equals("ConsumableStation", true) -> station = txt
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (parser.name.equals("ConsumableInfo", true) && inConsumable) {
                            inConsumable = false
                            if (colorCode.isNotEmpty() || percent >= 0) {
                                val isTri = colorCode.equals("CMY", true) || colorCode.length > 1
                                val label = when (colorCode.uppercase()) {
                                    "CMY" -> "Tri-Color Ink"
                                    "K" -> "Black Ink"
                                    "C" -> "Cyan Ink"
                                    "M" -> "Magenta Ink"
                                    "Y" -> "Yellow Ink"
                                    else -> "Cartridge ${station.ifEmpty { colorCode }}"
                                }
                                val hex = when (colorCode.uppercase()) {
                                    "CMY" -> "#7C4DFF"
                                    "C" -> "#00B0FF"
                                    "M" -> "#E91E63"
                                    "Y" -> "#FFD600"
                                    else -> "#212121"
                                }
                                list.add(
                                    SupplyCartridge(
                                        name = label,
                                        levelPercent = percent.coerceIn(-1, 100),
                                        colorHex = hex,
                                        isTriColor = isTri
                                    )
                                )
                            }
                        }
                        tag = ""
                    }
                }
                event = parser.next()
            }
        } catch (_: Exception) {
        }
        return list
    }

    private fun parseXmlTags(xml: String, onText: (String, String) -> Unit) {
        try {
            val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))
            var event = parser.eventType
            var currentTag = ""
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> currentTag = parser.name ?: ""
                    XmlPullParser.TEXT -> {
                        val txt = parser.text?.trim().orEmpty()
                        if (currentTag.isNotEmpty() && txt.isNotEmpty()) {
                            onText(currentTag, txt)
                        }
                    }
                    XmlPullParser.END_TAG -> currentTag = ""
                }
                event = parser.next()
            }
        } catch (_: Exception) {
        }
    }
}

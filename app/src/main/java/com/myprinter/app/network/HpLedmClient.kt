package com.myprinter.app.network

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader

data class HpDeviceDetails(
    val modelName: String = "",
    val productNumber: String = "",
    val serialNumber: String = "",
    val firmwareVersion: String = "",
    val supplies: List<SupplyCartridge> = emptyList(),
    val statusAlert: String? = null
)

/**
 * Queries HP's Embedded Web Server (LEDM XML) endpoints (/DevMgmt/...) in parallel with short timeouts.
 */
class HpLedmClient(private val context: Context) {

    suspend fun fetchHpDetails(host: String): HpDeviceDetails? = withContext(Dispatchers.IO) {
        val client = WifiNetworkHelper.createLanHttpClient(context, connectTimeoutMs = 1_400L, readTimeoutMs = 2_500L)

        val (productXml, consumableXml, statusXml) = coroutineScope {
            val p = async { fetchUrl(client, "http://$host/DevMgmt/ProductConfigDyn.xml") }
            val c = async { fetchUrl(client, "http://$host/DevMgmt/ConsumableConfigDyn.xml") }
            val s = async { fetchUrl(client, "http://$host/DevMgmt/ProductStatusDyn.xml") }
            Triple(p.await(), c.await(), s.await())
        }

        if (productXml == null && consumableXml == null) return@withContext null

        var model = ""
        var productNum = ""
        var serialNum = ""
        var firmware = ""

        if (productXml != null) {
            parseXmlTags(productXml) { tag, text ->
                when {
                    tag.equals("MakeAndModel", true) && model.isEmpty() -> model = text
                    tag.equals("ProductNumber", true) && productNum.isEmpty() -> productNum = text
                    tag.equals("SerialNumber", true) && serialNum.isEmpty() -> serialNum = text
                    tag.equals("Revision", true) && firmware.isEmpty() -> firmware = text
                }
            }
        }

        val supplies = if (consumableXml != null) parseHpConsumables(consumableXml) else emptyList()
        var alert: String? = null
        if (statusXml != null) {
            parseXmlTags(statusXml) { tag, text ->
                if (tag.equals("StatusCategory", true) && alert == null && !text.equals("ready", true) && !text.equals("genuineHP", true)) {
                    alert = text.replace(Regex("([a-z])([A-Z])"), "$1 $2").replaceFirstChar { it.uppercase() }
                }
            }
        }

        HpDeviceDetails(
            modelName = model,
            productNumber = productNum,
            serialNumber = serialNum,
            firmwareVersion = firmware,
            supplies = supplies,
            statusAlert = alert
        )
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

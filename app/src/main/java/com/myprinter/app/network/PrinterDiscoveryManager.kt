package com.myprinter.app.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets

data class DiscoveredPrinter(
    val ipAddress: String,
    val discoveryName: String,
    val modelName: String,
    val ippPort: Int = 631,
    val ippPath: String = "/ipp/print",
    val useTls: Boolean = false,
    val esclPort: Int? = null,
    val esclPath: String? = null,
    val supportsScan: Boolean = false,
    val uuid: String = "",
    val serialNumber: String = "",
    val productNumber: String = ""
)

/**
 * Discovers Wi-Fi LAN printers & scanners via mDNS (NsdManager) AND fast active subnet probing,
 * plus manual IP inspection. Holds a MulticastLock during discovery for reliable Android 10+ operation.
 */
class PrinterDiscoveryManager(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ippClient = IppClient(context)
    private val esclClient = EsclScannerClient(context)
    private val hpClient = HpLedmClient(context)

    private val _discovered = MutableStateFlow<List<DiscoveredPrinter>>(emptyList())
    val discoveredPrinters: StateFlow<List<DiscoveredPrinter>> = _discovered.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private var multicastLock: WifiManager.MulticastLock? = null
    private val activeListeners = mutableListOf<NsdManager.DiscoveryListener>()

    companion object {
        private val SERVICE_TYPES = listOf(
            "_ipp._tcp.",
            "_ipps._tcp.",
            "_uscan._tcp.",
            "_uscans._tcp.",
            "_pdl-datastream._tcp."
        )
    }

    fun startDiscovery(includeSubnetSweep: Boolean = true) {
        stopDiscovery()
        _isScanning.value = true

        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        multicastLock = wifiManager?.createMulticastLock("MyPrinterMdnsLock")?.apply {
            setReferenceCounted(false)
            try {
                acquire()
            } catch (_: Exception) {
            }
        }

        val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
        if (nsdManager != null) {
            for (serviceType in SERVICE_TYPES) {
                val listener = createDiscoveryListener(nsdManager, serviceType)
                try {
                    nsdManager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
                    activeListeners.add(listener)
                } catch (_: Exception) {
                }
            }
        }

        scope.launch {
            if (includeSubnetSweep) {
                sweepCurrentSubnet()
            } else {
                delay(6_000L)
            }
            // Automatically stop radio-heavy discovery after sweep + mDNS window
            delay(4_000L)
            stopDiscovery()
        }
    }

    fun stopDiscovery() {
        val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
        activeListeners.forEach { listener ->
            try {
                nsdManager?.stopServiceDiscovery(listener)
            } catch (_: Exception) {
            }
        }
        activeListeners.clear()
        try {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        } catch (_: Exception) {
        }
        multicastLock = null
        _isScanning.value = false
    }

    fun clearResults() {
        _discovered.value = emptyList()
    }

    suspend fun probeHost(rawHostOrIp: String): DiscoveredPrinter? = withContext(Dispatchers.IO) {
        val host = rawHostOrIp.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .removePrefix("ipp://")
            .substringBefore("/")
            .substringBefore(":")
        if (host.isBlank()) return@withContext null

        val workingIpp = ippClient.findWorkingIppEndpoint(host)
        val ippPort = workingIpp?.first ?: 631
        val ippPath = workingIpp?.second ?: "/ipp/print"
        val ippStatus = ippClient.queryPrinterStatus(host, ippPort, ippPath, false)
            ?: ippClient.queryPrinterStatus(host, ippPort, ippPath, true)

        val scannerCaps = esclClient.discoverScannerEndpoint(host)
        val hpDetails = hpClient.fetchHpDetails(host)

        val raw9100Open = if (ippStatus == null && scannerCaps == null && hpDetails == null) {
            isTcpPortOpen(host, 9100, 700)
        } else false

        if (ippStatus == null && scannerCaps == null && hpDetails == null && !raw9100Open) {
            return@withContext null
        }

        val model = hpDetails?.modelName?.takeIf { it.isNotBlank() }
            ?: ippStatus?.makeAndModel?.takeIf { it.isNotBlank() }
            ?: scannerCaps?.makeAndModel?.takeIf { it.isNotBlank() }
            ?: "Network Wi-Fi Printer ($host)"

        val discName = ippStatus?.printerName?.takeIf { it.isNotBlank() } ?: model
        val esclUri = scannerCaps?.baseUrl?.let { runCatching { java.net.URI(it) }.getOrNull() }

        val found = DiscoveredPrinter(
            ipAddress = host,
            discoveryName = discName,
            modelName = model,
            ippPort = ippPort,
            ippPath = ippPath,
            useTls = false,
            esclPort = esclUri?.port?.takeIf { it > 0 },
            esclPath = esclUri?.rawPath?.trim('/'),
            supportsScan = scannerCaps != null,
            uuid = ippStatus?.uuid.orEmpty(),
            serialNumber = hpDetails?.serialNumber?.ifBlank { scannerCaps?.serialNumber.orEmpty() }.orEmpty(),
            productNumber = hpDetails?.productNumber.orEmpty()
        )
        mergeDiscoveredPrinter(found)
        found
    }

    private suspend fun sweepCurrentSubnet() = coroutineScope {
        val localIp = WifiNetworkHelper.findLocalIpv4Address(context) ?: return@coroutineScope
        val prefix = localIp.substringBeforeLast('.', missingDelimiterValue = "")
        if (prefix.isBlank()) return@coroutineScope

        // Probe subnet in batches of 32 hosts so we don't exhaust file descriptors
        val allHosts = (1..254).map { "$prefix.$it" }.filter { it != localIp }
        for (chunk in allHosts.chunked(32)) {
            chunk.map { ip ->
                async(Dispatchers.IO) {
                    if (isTcpPortOpen(ip, 631, 320) || isTcpPortOpen(ip, 8080, 320) || isTcpPortOpen(ip, 9100, 320)) {
                        probeHost(ip)
                    }
                }
            }.awaitAll()
        }
    }

    private fun isTcpPortOpen(host: String, port: Int, timeoutMs: Int): Boolean {
        return try {
            val sf = WifiNetworkHelper.getWifiSocketFactory(context)
            sf.createSocket().use { s ->
                s.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun createDiscoveryListener(nsdManager: NsdManager, serviceType: String): NsdManager.DiscoveryListener {
        return object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String?) = Unit
            override fun onDiscoveryStopped(serviceType: String?) = Unit
            override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) = Unit
            override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) = Unit
            override fun onServiceLost(serviceInfo: NsdServiceInfo?) = Unit

            override fun onServiceFound(serviceInfo: NsdServiceInfo?) {
                if (serviceInfo == null) return
                scope.launch {
                    resolveServiceSafely(nsdManager, serviceInfo, serviceType)
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveServiceSafely(nsdManager: NsdManager, serviceInfo: NsdServiceInfo, serviceType: String) {
        try {
            nsdManager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo?, errorCode: Int) = Unit

                override fun onServiceResolved(resolved: NsdServiceInfo?) {
                    if (resolved == null) return
                    val hostAddr = resolved.host?.let { addr ->
                        if (addr is Inet4Address) addr.hostAddress else addr.hostAddress?.substringBefore('%')
                    } ?: return

                    val attrs = resolved.attributes
                    fun txt(key: String): String? = attrs[key]?.let { String(it, StandardCharsets.UTF_8) }

                    val serviceName = resolved.serviceName ?: hostAddr
                    val model = txt("ty")
                        ?: txt("product")?.removePrefix("(")?.removeSuffix(")")
                        ?: serviceName
                    val uuid = txt("UUID") ?: txt("uuid") ?: ""
                    val isScanService = serviceType.contains("_uscan")
                    val rp = txt("rp")?.let { if (it.startsWith("/")) it else "/$it" }
                    val rs = txt("rs")?.trim('/') ?: "eSCL"

                    scope.launch {
                        val base = DiscoveredPrinter(
                            ipAddress = hostAddr,
                            discoveryName = serviceName,
                            modelName = model,
                            ippPort = if (!isScanService && resolved.port > 0) resolved.port else 631,
                            ippPath = if (!isScanService && !rp.isNullOrBlank()) rp else "/ipp/print",
                            useTls = serviceType.contains("_ipps"),
                            esclPort = if (isScanService) resolved.port else null,
                            esclPath = if (isScanService) rs else null,
                            supportsScan = isScanService || txt("Scan")?.equals("T", true) == true,
                            uuid = uuid
                        )
                        mergeDiscoveredPrinter(base)
                        // Enrich details via direct HTTP/IPP probe
                        probeHost(hostAddr)
                    }
                }
            })
        } catch (_: Exception) {
        }
    }

    private fun mergeDiscoveredPrinter(incoming: DiscoveredPrinter) {
        _discovered.update { current ->
            val idx = current.indexOfFirst {
                it.ipAddress == incoming.ipAddress ||
                    (incoming.uuid.isNotBlank() && it.uuid == incoming.uuid)
            }
            if (idx < 0) {
                current + incoming
            } else {
                val existing = current[idx]
                val merged = existing.copy(
                    ipAddress = incoming.ipAddress.ifBlank { existing.ipAddress },
                    discoveryName = incoming.discoveryName.ifBlank { existing.discoveryName },
                    modelName = if (incoming.modelName.isNotBlank() && !incoming.modelName.startsWith("Network Wi-Fi"))
                        incoming.modelName else existing.modelName,
                    ippPort = if (incoming.ippPort != 631) incoming.ippPort else existing.ippPort,
                    ippPath = if (incoming.ippPath != "/ipp/print") incoming.ippPath else existing.ippPath,
                    esclPort = incoming.esclPort ?: existing.esclPort,
                    esclPath = incoming.esclPath ?: existing.esclPath,
                    supportsScan = existing.supportsScan || incoming.supportsScan,
                    uuid = incoming.uuid.ifBlank { existing.uuid },
                    serialNumber = incoming.serialNumber.ifBlank { existing.serialNumber },
                    productNumber = incoming.productNumber.ifBlank { existing.productNumber }
                )
                current.toMutableList().also { it[idx] = merged }
            }
        }
    }
}

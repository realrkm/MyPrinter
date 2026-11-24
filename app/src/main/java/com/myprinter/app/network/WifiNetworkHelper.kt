package com.myprinter.app.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.URI
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Collections
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

data class WifiDiagnostics(
    val isWifiEnabled: Boolean,
    val isConnectedToWifi: Boolean,
    val localIpAddress: String?,
    val subnetPrefix: String?,
    val ssidHint: String?
)

object WifiNetworkHelper {

    private val sharedPool = ConnectionPool(12, 2, TimeUnit.MINUTES)

    @Volatile
    private var cachedNetworkHandle: Long? = null

    @Volatile
    private var cachedBaseClient: OkHttpClient? = null

    private val lanTrustManager = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private val lanSslContext: SSLContext by lazy {
        SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(lanTrustManager), SecureRandom())
        }
    }

    fun findWifiNetwork(context: Context): Network? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        for (network in cm.allNetworks) {
            val caps = cm.getNetworkCapabilities(network) ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                return network
            }
        }
        return null
    }

    fun getDiagnostics(context: Context): WifiDiagnostics {
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val isWifiEnabled = wifiManager?.isWifiEnabled == true
        val wifiNetwork = findWifiNetwork(context)
        val localIp = findLocalIpv4Address(context, wifiNetwork)
        val subnet = localIp?.substringBeforeLast('.', missingDelimiterValue = "")
            ?.takeIf { it.isNotEmpty() }
        return WifiDiagnostics(
            isWifiEnabled = isWifiEnabled,
            isConnectedToWifi = wifiNetwork != null || localIp != null,
            localIpAddress = localIp,
            subnetPrefix = subnet,
            ssidHint = if (wifiNetwork != null) "Connected to Wi-Fi LAN" else null
        )
    }

    fun findLocalIpv4Address(context: Context, wifiNetwork: Network? = findWifiNetwork(context)): String? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (wifiNetwork != null) {
            val linkProps = cm.getLinkProperties(wifiNetwork)
            linkProps?.linkAddresses?.forEach { la ->
                val addr = la.address
                if (addr is Inet4Address && !addr.isLoopbackAddress) {
                    return addr.hostAddress
                }
            }
        }
        return try {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            interfaces
                .filter { it.isUp && !it.isLoopback && (it.name.startsWith("wlan") || it.name.startsWith("ap") || it.name.startsWith("eth")) }
                .flatMap { Collections.list(it.inetAddresses) }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { !it.isLoopbackAddress }
                ?.hostAddress
        } catch (_: Exception) {
            null
        }
    }

    fun isLanHost(host: String): Boolean {
        val clean = host.trim().lowercase().trimEnd('.')
        if (clean.endsWith(".local")) return true
        val parts = clean.split(".")
        if (parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }) {
            val a = parts[0].toInt()
            val b = parts[1].toInt()
            return a == 10 ||
                (a == 192 && b == 168) ||
                (a == 172 && b in 16..31) ||
                (a == 169 && b == 254) ||
                a == 127
        }
        return false
    }

    /**
     * Builds or normalizes a printer's Embedded Web Server (EWS) URL for a specific connected
     * printer IP address, defaulting to `https://<ipAddress>/` (e.g. `https://192.168.100.15/`)
     * and rewriting unresolvable mDNS `.local` hostnames or stale DHCP IPs to `ipAddress`.
     */
    fun normalizePrinterEwsUrl(
        rawUrl: String?,
        ipAddress: String,
        preferHttps: Boolean = true
    ): String {
        val cleanIp = ipAddress.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .substringBefore("/")
            .substringBefore(":")
            .trim()
        if (cleanIp.isEmpty()) return "https://127.0.0.1/"

        val defaultScheme = if (preferHttps) "https" else "http"
        val trimmedRaw = rawUrl?.trim().orEmpty()
        if (trimmedRaw.isEmpty()) {
            return "$defaultScheme://$cleanIp/"
        }

        val withScheme = if (trimmedRaw.contains("://")) trimmedRaw else "$defaultScheme://$trimmedRaw"
        val parsed = runCatching { URI(withScheme) }.getOrNull()
            ?: return "$defaultScheme://$cleanIp/"

        val rawHost = parsed.host?.trim()?.trimEnd('.')?.lowercase().orEmpty()
        val isMdnsHost = rawHost.endsWith(".local")
        val scheme = when {
            parsed.scheme.equals("https", ignoreCase = true) -> "https"
            preferHttps && (parsed.port == -1 || parsed.port == 80 || parsed.port == 443) -> "https"
            parsed.scheme.equals("http", ignoreCase = true) -> "http"
            else -> defaultScheme
        }

        val customPort = parsed.port.takeIf { it > 0 && it != 80 && it != 443 }
        val portPart = if (customPort != null) ":$customPort" else ""

        // Strip AirPrint fragment/path when rewriting an IPP mDNS printer-more-info URL to root EWS
        val pathPart = if (isMdnsHost) {
            "/"
        } else {
            val p = parsed.rawPath.orEmpty().ifEmpty { "/" }
            val q = parsed.rawQuery?.let { "?$it" }.orEmpty()
            val f = parsed.rawFragment?.let { "#$it" }.orEmpty()
            "$p$q$f"
        }

        return "$scheme://$cleanIp$portPart$pathPart"
    }

    /**
     * Probes the connected printer's Embedded Web Server over HTTPS (`https://<ip>/`) first,
     * falling back to `http://<ip>/` only if port 443 is closed while port 80 responds.
     */
    fun probePreferredEwsUrl(context: Context, ipAddress: String): String {
        val cleanIp = ipAddress.trim()
        if (cleanIp.isEmpty()) return "https://127.0.0.1/"

        val probeClient = createLanHttpClient(context, connectTimeoutMs = 1_500L, readTimeoutMs = 2_500L)
            .newBuilder()
            .followRedirects(false)
            .build()

        val httpsUrl = "https://$cleanIp/"
        try {
            probeClient.newCall(Request.Builder().url(httpsUrl).get().build()).execute().use { resp ->
                if (resp.code in 100..599) {
                    return httpsUrl
                }
            }
        } catch (_: Exception) {
        }

        val httpUrl = "http://$cleanIp/"
        try {
            probeClient.newCall(Request.Builder().url(httpUrl).get().build()).execute().use { resp ->
                val loc = resp.header("Location").orEmpty()
                if (loc.startsWith("https://", ignoreCase = true)) {
                    return httpsUrl
                }
                if (resp.code in 100..599) {
                    return httpUrl
                }
            }
        } catch (_: Exception) {
        }

        return httpsUrl
    }

    /**
     * Reuses a shared HTTP/1.1 & TLS keep-alive ConnectionPool bound to the active Wi-Fi interface,
     * eliminating repeated TCP/TLS handshakes across back-to-back scan and IPP requests.
     */
    fun createLanHttpClient(
        context: Context,
        connectTimeoutMs: Long = 3_000L,
        readTimeoutMs: Long = 60_000L
    ): OkHttpClient {
        val wifiNetwork = findWifiNetwork(context)
        val handle = wifiNetwork?.networkHandle ?: -1L

        val base = cachedBaseClient?.takeIf { cachedNetworkHandle == handle } ?: synchronized(this) {
            cachedBaseClient?.takeIf { cachedNetworkHandle == handle } ?: buildBaseClient(wifiNetwork).also {
                cachedNetworkHandle = handle
                cachedBaseClient = it
            }
        }

        return base.newBuilder()
            .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
            .build()
    }

    private fun buildBaseClient(wifiNetwork: Network?): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectionPool(sharedPool)
            .retryOnConnectionFailure(true)
            .sslSocketFactory(lanSslContext.socketFactory, lanTrustManager)
            .hostnameVerifier { hostname, session ->
                isLanHost(hostname) || HttpsURLConnection.getDefaultHostnameVerifier().verify(hostname, session)
            }

        if (wifiNetwork != null) {
            builder.socketFactory(wifiNetwork.socketFactory)
            builder.dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    return try {
                        wifiNetwork.getAllByName(hostname).toList()
                    } catch (_: Exception) {
                        Dns.SYSTEM.lookup(hostname)
                    }
                }
            })
        }
        return builder.build()
    }

    fun getWifiSocketFactory(context: Context): SocketFactory {
        return findWifiNetwork(context)?.socketFactory ?: SocketFactory.getDefault()
    }
}

package com.myprinter.app.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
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
        val clean = host.trim().lowercase()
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

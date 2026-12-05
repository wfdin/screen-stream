package com.example.screenstream.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/** Mendeteksi IP lokal (Wi-Fi, hotspot, Ethernet) dan perubahan jaringan. */
class NetworkMonitor(private val context: Context) {
    private var callback: ConnectivityManager.NetworkCallback? = null

    @Volatile
    private var onUrls: ((List<String>) -> Unit)? = null

    @Volatile
    var port: Int = 8080

    @Volatile
    var tokenQuery: String = ""

    @Volatile
    var accessEnabled: Boolean = true

    fun start(onUrls: (List<String>) -> Unit) {
        this.onUrls = onUrls
        publish()
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = publish()
            override fun onLost(network: Network) = publish()
            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) = publish()
            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) =
                publish()
        }
        try {
            manager.registerDefaultNetworkCallback(cb)
            callback = cb
        } catch (e: Exception) {
            Log.w(TAG, "gagal register network callback", e)
        }
    }

    fun stop() {
        callback?.let { cb ->
            try {
                context.getSystemService(ConnectivityManager::class.java)
                    .unregisterNetworkCallback(cb)
            } catch (e: Exception) {
                Log.w(TAG, "gagal unregister network callback", e)
            }
        }
        callback = null
        onUrls = null
    }

    fun publish() {
        val listener = onUrls ?: return
        listener(buildUrls())
    }

    fun buildUrls(): List<String> {
        val suffix = if (accessEnabled && tokenQuery.isNotBlank()) "?t=$tokenQuery" else ""
        return localIpAddresses().map { "http://$it:$port/$suffix" }
    }

    private fun localIpAddresses(): List<String> {
        val found = LinkedHashSet<String>()

        // Sumber utama: network aktif Android (Wi-Fi / hotspot / Ethernet).
        // getLinkProperties() mengembalikan IP yang benar-benar diberikan router,
        // tidak bergantung pada nama interface (bisa wlan0, wlan1, eth0, ap0, dll).
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val active = manager.activeNetwork
        val link = if (active != null) manager.getLinkProperties(active) else null
        if (link != null) {
            for (linkAddress in link.linkAddresses) {
                val address = linkAddress.address
                if (address is Inet4Address && isUsable(address)) {
                    address.hostAddress?.let { found.add(it) }
                }
            }
        }
        Log.d(
            TAG,
            "activeNetwork=$active, linkAddresses=${link?.linkAddresses?.size ?: 0}",
        )

        // Fallback / tambahan: enumerasi interface via java.net.
        val preferred = listOf("wlan0", "ap0", "swlan0", "eth0", "wlan1")
        val interfaces: List<NetworkInterface> = try {
            NetworkInterface.getNetworkInterfaces().asSequence().toList()
        } catch (e: Exception) {
            emptyList()
        }
        val sorted = interfaces.sortedBy { iface ->
            val index = preferred.indexOf(iface.name)
            if (index < 0) 99 else index
        }
        for (iface in sorted) {
            val addresses: List<InetAddress> = try {
                iface.inetAddresses.asSequence().toList()
            } catch (e: Exception) {
                emptyList()
            }
            for (address in addresses) {
                if (address is Inet4Address && isUsable(address)) {
                    val host = address.hostAddress ?: continue
                    found.add(host)
                    Log.d(
                        TAG,
                        "iface=${iface.name} ipv4=$host siteLocal=${address.isSiteLocalAddress}",
                    )
                }
            }
        }

        val result = found.toList()
        Log.d(TAG, "daftar IP lokal: $result")
        return result
    }

    /** IPv4 unicast yang bisa dipakai client LAN. */
    private fun isUsable(address: Inet4Address): Boolean {
        if (address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isAnyLocalAddress
        ) {
            return false
        }
        val bytes = address.address
        if (bytes.size != 4) return false
        if (bytes[0] == 0.toByte()) return false
        if (bytes[0] == 169.toByte() && bytes[1] == 254.toByte()) return false
        if (bytes[0] == 100.toByte() && bytes[1].toInt() in 64..127) return false
        return true
    }

    private companion object {
        const val TAG = "ScreenStream"
    }
}

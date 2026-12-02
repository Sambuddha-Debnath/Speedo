package com.speedo.car.link

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.speedo.car.Glance
import com.speedo.car.NetworkStatus
import java.net.Inet4Address
import java.net.NetworkInterface

/** Watches Wi-Fi (normally the iPhone's Personal Hotspot) and Speedo's address on it. */
class NetworkWatcher(context: Context) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var registered = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = publish(caps)
        override fun onLost(network: Network) = publish(null)
    }

    fun start() {
        if (registered) return
        runCatching { connectivity?.registerDefaultNetworkCallback(callback) }.onSuccess { registered = true }
        publish(connectivity?.activeNetwork?.let { connectivity.getNetworkCapabilities(it) })
    }

    fun stop() {
        if (registered) runCatching { connectivity?.unregisterNetworkCallback(callback) }
        registered = false
    }

    private fun publish(caps: NetworkCapabilities?) {
        val status = NetworkStatus(
            wifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true,
            internet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true,
            address = localAddress(),
        )
        val before = Glance.state.value.network
        Glance.update { it.copy(network = status) }
        if (before != status) {
            Glance.log(
                when {
                    status.onIphoneHotspot -> "On the iPhone hotspot at ${status.address}" + if (status.internet) " with internet" else " (no internet yet)"
                    status.wifi -> "On Wi-Fi at ${status.address}"
                    else -> "No Wi-Fi"
                },
            )
        }
    }

    companion object {
        fun localAddress(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .sortedBy { if (it.name.startsWith("wlan")) 0 else 1 }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
                ?.hostAddress
        }.getOrNull()
    }
}

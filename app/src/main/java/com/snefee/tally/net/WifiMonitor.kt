package com.snefee.tally.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// Tells whether a Wi-Fi network is up and on which interface (e.g. wlan0).
// Traffic is only counted while this says "up".
class WifiMonitor(context: Context) {

    data class State(val up: Boolean = false, val iface: String? = null)

    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    // Known Wi-Fi networks and their interface names (null until link properties arrive).
    private val networks = HashMap<Network, String?>()

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var registered = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            synchronized(networks) { networks.putIfAbsent(network, null) }
            publish()
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            synchronized(networks) { networks[network] = linkProperties.interfaceName }
            publish()
        }

        override fun onLost(network: Network) {
            synchronized(networks) { networks.remove(network) }
            publish()
        }
    }

    fun start() {
        if (registered) return

        // NOT_VPN matters: while our VPN is up it reports the Wi-Fi transport as well.
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        connectivity.registerNetworkCallback(request, callback)
        registered = true
    }

    fun stop() {
        if (!registered) return

        try {
            connectivity.unregisterNetworkCallback(callback)
        } catch (e: IllegalArgumentException) {
            // Already unregistered, nothing to do.
        }
        registered = false

        synchronized(networks) { networks.clear() }
        publish()
    }

    private fun publish() {
        val snapshot = synchronized(networks) {
            State(up = networks.isNotEmpty(), iface = networks.values.firstOrNull { it != null })
        }
        _state.value = snapshot
    }
}

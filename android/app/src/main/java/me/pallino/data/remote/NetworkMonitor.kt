package me.pallino.data.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged

/** Registered only while the activity is started. No permanent connectivity listener. */
class NetworkMonitor(context: Context) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    fun changes() = callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { trySend(Unit) }
        }
        manager.registerDefaultNetworkCallback(callback)
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }.conflate()

    /** Whether there is internet, as the phone itself says: a Wi-Fi that leads nowhere, or waits for a sign-in, is none. */
    fun online() = callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) { trySend(networkCapabilities.reachInternet()) }
            override fun onLost(network: Network) { trySend(false) }
        }
        // with no network at all the callback says nothing
        trySend(manager.getNetworkCapabilities(manager.activeNetwork)?.reachInternet() == true)
        manager.registerDefaultNetworkCallback(callback)
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }.conflate().distinctUntilChanged()

    private fun NetworkCapabilities.reachInternet() = hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}

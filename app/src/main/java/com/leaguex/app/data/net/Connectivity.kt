package com.leaguex.app.data.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Whether the phone can reach the internet right now. The offline banner and every backend call read it. */
interface Connectivity {
    val online: StateFlow<Boolean>
}

/** [Connectivity] from Android's default network, kept up to date as the phone joins and leaves networks. */
class AndroidConnectivity(context: Context) : Connectivity {

    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val state = MutableStateFlow(onlineNow())

    override val online: StateFlow<Boolean> = state

    init {
        manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = update()
            override fun onLost(network: Network) = update()
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = update()
        })
    }

    private fun update() {
        state.value = onlineNow()
    }

    private fun onlineNow(): Boolean {
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}

package com.example.inbox.rules

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Whether the device currently has a route to the network.
 *
 * Screens refresh the moment it comes back instead of waiting for their next
 * poll, which is what turns a stale cached inbox into a current one.
 */
object Connectivity {
    var online by mutableStateOf(true)
        private set

    fun install(context: Context) {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return
        val main = Handler(Looper.getMainLooper())
        online = manager.activeNetwork != null
        // Without the callback the app only loses the early refresh; its polls still find the network.
        runCatching {
            manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { main.post { online = true } }
                override fun onLost(network: Network) { main.post { online = false } }
            })
        }
    }
}

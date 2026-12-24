package ng.transporter.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network

enum class NetworkChange {
    /** A network to use came up, or the phone moved to another one (Wi-Fi to mobile data). */
    BACK,
    /** The network in use went away. */
    LOST,
}

/** Tells [RealtimeClient] when the phone's network changes. An interface so tests can change it by hand. */
interface NetworkSignal {
    /** Starts watching; the returned function stops. */
    fun watch(onChange: (NetworkChange) -> Unit): () -> Unit

    object None : NetworkSignal {
        override fun watch(onChange: (NetworkChange) -> Unit): () -> Unit = {}
    }
}

/** The phone's default network, from ConnectivityManager. */
class AndroidNetworkSignal(private val context: Context) : NetworkSignal {
    override fun watch(onChange: (NetworkChange) -> Unit): () -> Unit {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return {}
        val callback = object : ConnectivityManager.NetworkCallback() {
            // The network already in use is announced first: that is no change.
            private var current: Network? = runCatching { manager.activeNetwork }.getOrNull()

            override fun onAvailable(network: Network) {
                if (network == current) return
                current = network
                onChange(NetworkChange.BACK)
            }

            override fun onLost(network: Network) {
                if (network == current) {
                    current = null
                    onChange(NetworkChange.LOST)
                }
            }
        }
        return runCatching {
            manager.registerDefaultNetworkCallback(callback)
            val stop: () -> Unit = { runCatching { manager.unregisterNetworkCallback(callback) } }
            stop
        }.getOrElse { {} }
    }
}
